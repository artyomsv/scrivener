package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.storage.MemoryList;
import docvault.service.storage.NewObject;
import docvault.service.storage.ObjectId;
import docvault.service.storage.ObjectKind;
import docvault.service.storage.TestFiles;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.web.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The daily work comes while the content of a file is still on its way (part 02, 12.2 and 12.3).
 */
@Covers({"FR-21", "NFR-55"})
class ObjectPurgeUploadTest {

    private static final long SIZE = 100_000;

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

    /** In the middle of the content so many minutes pass, and then the daily work comes. */
    private ObjectId write(Owner owner, int minutes) {
        InputStream content =
                TestFiles.during(
                        TestFiles.pdf(SIZE),
                        () -> {
                            TestPurge.passMinutes(owner.record(), minutes);
                            TestPurge.purge(
                                            test.memory.sql(),
                                            test.store,
                                            new MemoryList(),
                                            () -> true)
                                    .round();
                        });
        return test.files.write(
                owner.vault().id(),
                owner.session(),
                new NewObject(ObjectKind.UPLOAD_FILE, owner.record(), SIZE),
                content,
                (tx, ref, vault, file) -> {});
    }
}
