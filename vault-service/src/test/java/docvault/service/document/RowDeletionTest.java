package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.OneConnection;
import docvault.service.db.RowLocks;
import docvault.service.document.TestUploads.Rows;
import docvault.service.document.dao.RowDeletionDao;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.dao.FileDeletionDao;
import docvault.service.vault.DataKeys;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The keys and rows of an upload or a document (docs/spec/02, section 14.1). The numbers are the
 * uploads, documents, data keys, files and marked files that the user still has.
 */
@Covers({"FR-10", "NFR-55"})
class RowDeletionTest {

    private final RowDeletion rows =
            new RowDeletion(
                    new RowDeletionDao(),
                    new FileDeletion(new FileDeletionDao()),
                    new DataKeys(new DataKeyDao()),
                    Duration.ofHours(1));

    private final TestVaults users = new TestVaults(new OneConnection(2));

    @AfterEach
    void close() {
        users.close();
    }

    @Test
    void anUploadGoesWithAllItsRows() {
        String user = users.add();
        Rows gone = TestUploads.add(users, user, 2);
        TestUploads.add(users, user, 1);
        assertEquals("2 3 10 2 0", TestUploads.counts(users, user));

        delete(user, gone.upload());

        assertEquals("1 1 4 2 1", TestUploads.counts(users, user));
        delete(user, gone.upload());
        assertEquals("1 1 4 2 1", TestUploads.counts(users, user));
    }

    @Test
    void aFileStaysUntilItsLastDocumentGoes() {
        String user = users.add();
        Rows upload = TestUploads.add(users, user, 2);
        assertEquals("1 2 6 1 0", TestUploads.counts(users, user));

        delete(user, upload.documents().getFirst());
        assertEquals("1 1 4 1 0", TestUploads.counts(users, user));
        delete(user, upload.documents().getFirst());
        assertEquals("1 1 4 1 0", TestUploads.counts(users, user));
        delete(user, upload.documents().getLast());
        assertEquals("0 0 0 1 1", TestUploads.counts(users, user));
    }

    /** Without the lock each of them sees the document of the other one, and the file stays. */
    @Test
    void theLastTwoDocumentsCanGoAtTheSameTime() throws Exception {
        String user = users.add();
        Rows upload = TestUploads.add(users, user, 2);
        CountDownLatch firstIsDone = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<Integer> first =
                    threads.submit(() ->
                            users.with(
                                    user,
                                    (tx, vault) -> {
                                        rows.delete(tx, vault, upload.documents().getFirst());
                                        firstIsDone.countDown();
                                        return untilSomebodyWaits();
                                    }));
            await(firstIsDone);
            Future<?> second =
                    threads.submit(() -> delete(user, upload.documents().getLast()));
            first.get(1, TimeUnit.MINUTES);
            second.get(1, TimeUnit.MINUTES);
        }

        assertEquals("0 0 0 1 1", TestUploads.counts(users, user));
    }

    /** Its data key was only in the memory of the process that wrote it. */
    @Test
    void aFileThatIsStillWrittenStays() {
        String user = users.add();
        Rows young = TestUploads.addUnfinished(users, user, 0);
        Rows old = TestUploads.addUnfinished(users, user, 61);

        delete(user, young.upload());
        delete(user, old.upload());

        assertEquals("0 0 0 2 1", TestUploads.counts(users, user));
    }

    /** User B has the proof of the vault of A, or names the IDs of A in the own vault. */
    @Test
    void nothingOfAnotherUserGoes() {
        String a = users.add();
        String b = users.add();
        Rows upload = TestUploads.add(users, a, 1);
        VaultRef vaultOfA = users.load(a);
        String all = TestUploads.counts(users, a);

        delete(b, upload.upload());
        delete(b, upload.documents().getFirst());
        users.holds(
                b,
                vaultOfA,
                (tx, vault) -> {
                    rows.delete(tx, vault, upload.upload());
                    rows.delete(tx, vault, upload.documents().getFirst());
                    return true;
                });

        assertEquals(all, TestUploads.counts(users, a));
    }

    /** The type is a part of the name of a key. */
    @Test
    void onlyKeysOfThisTypeGo() {
        String user = users.add();
        Rows upload = TestUploads.add(users, user, 1);
        DataKeys keys = new DataKeys(new DataKeyDao());

        users.with(
                user,
                (tx, vault) -> {
                    keys.deleteAll(tx, vault, "upload", List.of(upload.file(), UUID.randomUUID()));
                    keys.deleteAll(tx, vault, "document", List.of());
                    return "";
                });
        assertEquals("1 1 4 1 0", TestUploads.counts(users, user));
    }

    private void delete(String user, UploadId upload) {
        users.with(
                user,
                (tx, vault) -> {
                    rows.delete(tx, vault, upload);
                    return upload;
                });
    }

    private void delete(String user, DocumentId document) {
        users.with(
                user,
                (tx, vault) -> {
                    rows.delete(tx, vault, document);
                    return document;
                });
    }

    private static int untilSomebodyWaits() {
        try {
            for (int tries = 0; tries < 300; tries++) {
                int waiting = RowLocks.waiting();
                if (waiting > 0) {
                    return waiting;
                }
                Thread.sleep(100);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw new IllegalStateException("Nobody waits for the lock");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The other thread did not come");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
