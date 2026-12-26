package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.RowDeletionDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.dao.FileDeletionDao;
import docvault.service.vault.RecordName;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.TwoTransactions;
import docvault.service.vault.dao.VaultRef;
import java.time.Duration;
import java.util.List;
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
                    new UploadDao(),
                    new DocumentDao(),
                    new FileDeletion(new FileDeletionDao()),
                    TestDataKeys.create(),
                    Duration.ofHours(1));

    private final TestVaults users = new TestVaults();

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
        try (TwoTransactions both = new TwoTransactions(users)) {
            both.secondWaits(
                    user,
                    (tx, vault) -> {
                        rows.delete(tx, vault, upload.documents().getFirst());
                        return upload;
                    },
                    (tx, vault) -> {
                        rows.delete(tx, vault, upload.documents().getLast());
                        return true;
                    });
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
        List<RecordName> others =
                List.of(
                        new RecordName("upload", upload.file()),
                        new RecordName("document", upload.upload().value()));

        users.with(
                user,
                (tx, vault) -> {
                    TestDataKeys.create().deleteAll(tx, vault, others);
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
}
