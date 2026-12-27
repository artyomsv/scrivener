package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.storage.MemoryList;
import docvault.service.storage.NewObject;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectKind;
import docvault.service.storage.ObjectName;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.StoreFault;
import docvault.service.storage.TestFiles;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.web.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The daily work comes while the content of a file is still on its way (part 02, 12.2 and 12.3).
 */
@Covers({"FR-21", "NFR-55"})
class ObjectPurgeUploadTest {

    private static final long SIZE = 100_000;

    private static final String NAME =
            "SELECT object_name FROM vault.stored_object WHERE owner_id = ?";

    private final TestFiles test = new TestFiles();

    @AfterEach
    void close() {
        test.close();
    }

    @Test
    void aWriteThatIsYoungEnoughEndsWell() throws IOException {
        Owner owner = test.owner();

        ObjectId id = write(owner, 59);

        assertEquals(List.of("STORED key 1"), test.rows(owner));
        assertArrayEquals(TestFiles.pdf(SIZE).readAllBytes(), test.read(owner, id));
    }

    /** The user gets a refusal and sends the file again. No row says that the file is complete. */
    @Test
    void aWriteAfterTheLimitIsRefusedAndANewOneWorks() throws IOException {
        Owner owner = test.owner();

        TestFiles.assertRefused(ErrorCode.SERVICE_UNAVAILABLE, () -> write(owner, 61));
        assertEquals(List.of(), test.rows(owner));

        ObjectId id = write(owner, 0);
        assertEquals(List.of("STORED key 1"), test.rows(owner));
        assertArrayEquals(TestFiles.pdf(SIZE).readAllBytes(), test.read(owner, id));
    }

    /** The service gave up, and S3 finishes the file when a round has already looked. */
    @Test
    void aFileThatS3FinishesLateGoesToo() {
        Owner owner = test.owner();
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);
        TestFiles.assertRefused(ErrorCode.SERVICE_UNAVAILABLE, () -> write(owner, 0));
        test.store.fault = Optional.empty();

        round();
        assertEquals(List.of("DELETE_PENDING f"), test.rows(owner));
        test.store.files.put(name(owner), new byte[1]);

        TestPurge.passMinutes(owner.record(), (int) ObjectStore.LONGEST_WRITE.toMinutes() + 1);
        round();
        assertEquals(List.of(), test.rows(owner));
        assertTrue(test.store.files.isEmpty());
    }

    /** The round marks the row and cannot delete the file. The write must not take it back. */
    @Test
    void aMarkedWriteNeverBecomesComplete() {
        Owner owner = test.owner();
        InputStream content =
                TestFiles.during(
                        TestFiles.pdf(SIZE),
                        () -> {
                            TestPurge.passMinutes(owner.record(), 61);
                            test.store.fault = Optional.of(StoreFault.OTHER);
                            round();
                            test.store.fault = Optional.empty();
                        });

        TestFiles.assertRefused(ErrorCode.SERVICE_UNAVAILABLE, () -> write(owner, content));

        assertEquals(List.of("DELETE_PENDING t"), test.rows(owner));
        round();
        assertEquals(List.of(), test.rows(owner));
        assertTrue(test.store.files.isEmpty());
    }

    private void round() {
        TestPurge.purge(test.memory.sql(), test.store, new MemoryList(), () -> true).round();
    }

    private ObjectName name(Owner owner) {
        return test.memory
                .sql()
                .asWorker(tx ->
                        tx.one(
                                        NAME,
                                        statement -> statement.setObject(1, owner.record()),
                                        row -> new ObjectName(row.getObject(1, UUID.class)))
                                .orElseThrow());
    }

    /** In the middle of the content so many minutes pass, and then the daily work comes. */
    private ObjectId write(Owner owner, int minutes) {
        InputStream content =
                TestFiles.during(
                        TestFiles.pdf(SIZE),
                        () -> {
                            TestPurge.passMinutes(owner.record(), minutes);
                            round();
                        });
        return write(owner, content);
    }

    private ObjectId write(Owner owner, InputStream content) {
        return test.files.write(
                owner.vault().id(),
                owner.session(),
                new NewObject(ObjectKind.UPLOAD_FILE, owner.record(), SIZE),
                content,
                (tx, ref, vault, file) -> {});
    }
}
