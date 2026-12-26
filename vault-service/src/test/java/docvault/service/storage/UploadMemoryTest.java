package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.AnnouncedUpload;
import docvault.service.document.StoredUpload;
import docvault.service.document.UploadId;
import docvault.service.document.UploadStream;
import docvault.service.job.UsedMemory;
import docvault.service.storage.TestFiles.Owner;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

/**
 * How much memory one upload holds while it runs (docs/spec/05, section 3.4), with the real client
 * of S3 and the real database. It looks while the client waits for the next bytes, so each buffer
 * of the way is still in use.
 */
@Covers({"FR-21", "NFR-24"})
class UploadMemoryTest {

    /** The largest file (L11). */
    private static final long LARGEST = 50_000_000;

    private static final long LIMIT = 8L * 1024 * 1024;

    @Test
    void theLargestFileHoldsAtMostEightMebibytes() {
        try (TestObjectStore server = TestObjectStore.start();
                S3ObjectStore store = server.open(TestObjectStore.VAULT)) {
            long most = mostMemory(store);

            assertTrue(most <= LIMIT, () -> "The upload held " + most + " bytes");
        }
    }

    /** The planted fault: this storage keeps the whole file, and the measurement must see it. */
    @Test
    void aStorageThatKeepsTheWholeFileIsFound() {
        long most = mostMemory(new MemoryStore());

        assertTrue(most > LIMIT, () -> "The upload held only " + most + " bytes");
    }

    private static long mostMemory(ObjectStore store) {
        try (TestFiles test = new TestFiles()) {
            UploadStream uploads =
                    new UploadStream(TestFiles.files(test.memory, test.memory.sql(), store));
            Owner owner = test.owner();
            // The first upload loads the classes and opens the connections. They stay.
            send(uploads, owner, 100_000, TestFiles.pdf(100_000));
            UsedMemory memory = new UsedMemory();

            send(uploads, owner, LARGEST, watched(memory));

            return memory.most();
        }
    }

    private static void send(UploadStream uploads, Owner owner, long size, InputStream body) {
        StoredUpload stored =
                uploads.store(
                        owner.vault().id(),
                        owner.session(),
                        new AnnouncedUpload(new UploadId(owner.record()), size),
                        body,
                        (tx, ref, vault, file) -> {});
        assertEquals(size, stored.trueBytes());
    }

    /** Looks at the first bytes, at the last ones, and nine times between them. */
    private static InputStream watched(UsedMemory memory) {
        return new FilterInputStream(TestFiles.pdf(LARGEST)) {

            private long place;
            private long nextLook;

            @Override
            public int read(byte[] target, int offset, int count) throws IOException {
                int got = super.read(target, offset, count);
                place += Math.max(got, 0);
                if (place >= nextLook) {
                    memory.look();
                    nextLook += LARGEST / 10;
                }
                return got;
            }
        };
    }
}
