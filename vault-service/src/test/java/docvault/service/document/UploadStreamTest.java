package docvault.service.document;

import static docvault.service.storage.TestFiles.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.storage.StoreFault;
import docvault.service.storage.TestFiles;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.storage.TestText;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The content of an upload on its way into the storage (docs/spec/05, section 3.4). */
@Covers({"FR-21", "NFR-24"})
class UploadStreamTest {

    /** Three locked parts. */
    private static final int SIZE = 2_500_000;

    /** S3 can finish a file after a failed write, so its row waits before it goes. */
    private static final String WAITS = "DELETE_PENDING f";

    private static final UploadEnd NOTHING = (tx, ref, vault, file) -> {};

    private final TestFiles test = new TestFiles();
    private final UploadStream uploads = new UploadStream(test.files);
    private final Owner owner = test.owner();

    @AfterEach
    void close() {
        test.close();
    }

    /** The sizes are around the 1,024 bytes that are read before the rest. */
    @ParameterizedTest
    @ValueSource(ints = {10, 1023, 1024, 1025, SIZE})
    void aFileIsStoredWithItsTypeSizeAndHash(int size)
            throws IOException, NoSuchAlgorithmException {
        List<StoredUpload> written = new ArrayList<>();

        StoredUpload stored =
                store(size, TestFiles.pdf(size), (tx, ref, vault, file) -> written.add(file));

        byte[] content = TestFiles.pdf(size).readAllBytes();
        assertEquals(size, content.length);
        assertEquals(
                new StoredUpload(stored.objectId(), MediaType.PDF, size, sha256(content)), stored);
        assertEquals(List.of(stored), written);
        assertEquals(List.of("STORED key 1"), test.rows(owner));
        assertArrayEquals(content, test.read(owner, stored.objectId()));
    }

    /** The mark of a PDF counts only when it is whole inside of the first 1,024 bytes. */
    @Test
    void theLastPlaceOfTheMarkIsPermitted() {
        assertEquals(MediaType.PDF, store(5000, markAt(1019, 5000), NOTHING).mediaType());

        assertRefused(ErrorCode.FILE_TYPE_REFUSED, () -> store(5000, markAt(1020, 5000), NOTHING));
    }

    /** Without a row, nothing was sent: the row comes before the first byte of a file. */
    @ParameterizedTest
    @ValueSource(ints = {1, 1024, SIZE})
    void aWrongTypeIsRefusedBeforeTheStorage(int size) {
        assertRefused(ErrorCode.FILE_TYPE_REFUSED, () -> store(size, new TestText(size), NOTHING));

        assertEquals(List.of(), test.rows(owner));
        assertTrue(test.store.files.isEmpty());
    }

    /** The last one would never end if somebody read it to its end. */
    @ParameterizedTest
    @CsvSource({
        "100, 99",
        "100, 101",
        "1024, 1023",
        "1024, 1025",
        "2500000, 100",
        "2500000, 2499999",
        "2500000, 2500001",
        "2500000, 9000000000000000000"
    })
    void anotherSizeThanAnnouncedIsRefused(long announced, long real) {
        List<StoredUpload> written = new ArrayList<>();

        assertRefused(
                ErrorCode.SIZE_MISMATCH,
                () ->
                        store(
                                announced,
                                TestFiles.pdf(real),
                                (tx, ref, vault, file) -> written.add(file)));

        assertEquals(List.of(), written);
        assertNoFile();
    }

    /** The byte after the announced ones shows that there are more. No other one is read. */
    @ParameterizedTest
    @ValueSource(ints = {10, 1022, 1023, 1024, 2000})
    void aBodyThatIsTooLongIsNotReadToItsEnd(int announced) throws IOException {
        InputStream body = markAt(0, 5000);

        assertRefused(ErrorCode.SIZE_MISMATCH, () -> store(announced, body, NOTHING));

        assertEquals(5000 - announced - 1, body.available());
    }

    /** The rest could have been right, so the upload must not be deleted for its type. */
    @Test
    void aShortBodyOfAWrongTypeHasTheWrongSize() {
        assertRefused(ErrorCode.SIZE_MISMATCH, () -> store(SIZE, new TestText(5), NOTHING));
        assertRefused(ErrorCode.SIZE_MISMATCH, () -> store(SIZE, new TestText(0), NOTHING));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 500, 1_500_000})
    void aBodyThatBreaksHasTheWrongSize(int place) throws IOException {
        InputStream broken = InputStream.nullInputStream();
        broken.close();
        InputStream start =
                place == 0 ? new ByteArrayInputStream(new byte[0]) : TestFiles.pdf(place);

        assertRefused(
                ErrorCode.SIZE_MISMATCH,
                () -> store(SIZE, new SequenceInputStream(start, broken), NOTHING));

        assertNoFile();
    }

    @Test
    void aFaultOfTheStorageIsNoWrongSize() throws IOException {
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);

        InputStream body = markAt(0, 5000);
        assertRefused(ErrorCode.SERVICE_UNAVAILABLE, () -> store(5000, body, NOTHING));

        assertEquals(5000, body.available(), "somebody has read the body");
        assertEquals(List.of(), test.rows(owner));
    }

    @Test
    void aRefusedRecordTakesTheFileWithIt() {
        assertRefused(
                ErrorCode.STATE_CONFLICT,
                () ->
                        store(
                                SIZE,
                                TestFiles.pdf(SIZE),
                                (tx, ref, vault, file) -> {
                                    throw new Refusal(ErrorCode.STATE_CONFLICT);
                                }));

        assertEquals(List.of(WAITS), test.rows(owner));
    }

    /** After a collision the last transaction runs again, and the hash must not be another one. */
    @Test
    void aSecondEndGetsTheSameFile() throws IOException, NoSuchAlgorithmException {
        List<StoredUpload> written = new ArrayList<>();
        byte[] content = TestFiles.pdf(SIZE).readAllBytes();
        InputStream start = new ByteArrayInputStream(content, 0, 2000);
        InputStream rest =
                TestFiles.during(
                        new ByteArrayInputStream(content, 2000, SIZE - 2000),
                        () -> test.memory.failNextCommit("40001"));

        StoredUpload stored =
                store(
                        SIZE,
                        new SequenceInputStream(start, rest),
                        (tx, ref, vault, file) -> written.add(file));

        assertEquals(sha256(content), stored.sha256());
        assertEquals(List.of(stored, stored), written);
        assertEquals(List.of("STORED key 1"), test.rows(owner));
    }

    /** The hash of a file can tell which paper it is. */
    @Test
    void theTextOfAStoredFileShowsNoHash() {
        StoredUpload stored = store(SIZE, TestFiles.pdf(SIZE), NOTHING);

        assertEquals(
                "StoredUpload[" + stored.objectId().value() + ", 2500000 bytes]",
                stored.toString());
    }

    private StoredUpload store(long announced, InputStream body, UploadEnd end) {
        return uploads.store(
                owner.vault().id(),
                owner.session(),
                new AnnouncedUpload(new UploadId(owner.record()), announced),
                body,
                end);
    }

    private void assertNoFile() {
        assertTrue(
                test.rows(owner).stream().allMatch(WAITS::equals),
                () -> test.rows(owner).toString());
        assertTrue(test.store.files.isEmpty());
    }

    private static InputStream markAt(int place, int size) {
        byte[] file = new byte[size];
        byte[] mark = "%PDF-".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(mark, 0, file, place, mark.length);
        return new ByteArrayInputStream(file);
    }

    private static String sha256(byte[] content) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }
}
