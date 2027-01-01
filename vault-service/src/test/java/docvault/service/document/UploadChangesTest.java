package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.ChangeSink;
import docvault.service.db.OneConnection;
import docvault.service.db.RecordChange;
import docvault.service.db.Tx;
import docvault.service.document.TestUploads.Rows;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.RowDeletionDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.dao.FileDeletionDao;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** What the browsers of a user hear of uploads and documents (docs/spec/03, section 12.1). */
@Covers("FR-10")
class UploadChangesTest {

    private interface Step {
        void in(Tx tx, VaultRef vault);
    }

    private static final byte[] CONTENT = {1, 1};

    private final UploadDao uploads = new UploadDao();
    private final DocumentDao documents = new DocumentDao();
    private final RowDeletion rows =
            new RowDeletion(
                    new Vaults(new VaultDao()),
                    new RowDeletionDao(),
                    uploads,
                    documents,
                    new FileDeletion(new FileDeletionDao()),
                    TestDataKeys.create(),
                    Duration.ofHours(1));

    private final OneConnection connection = new OneConnection();
    private final TestVaults users = new TestVaults(connection);
    private final String user = users.add();

    @AfterEach
    void close() {
        users.close();
    }

    @Test
    void aNewAndAChangedRecordComeWithTheirVersion() {
        UploadId upload = new UploadId(UUID.randomUUID());
        DocumentId document = new DocumentId(UUID.randomUUID());

        assertEquals(
                List.of("UPLOAD 1 " + upload.value(), "DOCUMENT 1 " + document.value()),
                heard(
                        user,
                        (tx, vault) -> {
                            uploads.add(tx, vault, upload, CONTENT);
                            documents.add(tx, vault, document, upload, CONTENT);
                        }));
        assertEquals(
                List.of("UPLOAD 2 " + upload.value(), "DOCUMENT 2 " + document.value()),
                heard(
                        user,
                        (tx, vault) -> {
                            uploads.update(tx, vault, upload, 1, CONTENT);
                            documents.update(tx, vault, document, 1, CONTENT);
                        }));
    }

    @Test
    void aDeletedDocumentComesWithItsLastVersion() {
        Rows upload = TestUploads.add(users, user, 2);
        DocumentId gone = upload.documents().getFirst();
        heard(user, (tx, vault) -> documents.update(tx, vault, gone, 1, CONTENT));

        assertEquals(
                List.of("DOCUMENT 2 " + gone.value()),
                heard(user, (tx, vault) -> rows.delete(tx, vault, gone)));
        assertEquals(List.of(), heard(user, (tx, vault) -> rows.delete(tx, vault, gone)));
    }

    /** The database would delete the documents without a word. */
    @Test
    void theDocumentsOfADeletedUploadComeToo() {
        Rows upload = TestUploads.add(users, user, 2);
        TestUploads.add(users, user, 1);
        DocumentId changed = upload.documents().getFirst();
        heard(user, (tx, vault) -> documents.update(tx, vault, changed, 1, CONTENT));
        heard(user, (tx, vault) -> uploads.update(tx, vault, upload.upload(), 1, CONTENT));
        heard(user, (tx, vault) -> uploads.update(tx, vault, upload.upload(), 2, CONTENT));

        List<String> all =
                List.of(
                        "DOCUMENT 1 " + upload.documents().getLast().value(),
                        "DOCUMENT 2 " + changed.value(),
                        "UPLOAD 3 " + upload.upload().value());
        assertEquals(
                all,
                heard(user, (tx, vault) -> rows.delete(tx, vault, upload.upload())).stream()
                        .sorted()
                        .toList());
        assertEquals(
                List.of(), heard(user, (tx, vault) -> rows.delete(tx, vault, upload.upload())));
    }

    @Test
    void anUploadThatGoesWithItsLastDocumentComesToo() {
        Rows upload = TestUploads.add(users, user, 1);
        DocumentId last = upload.documents().getFirst();

        assertEquals(
                List.of("DOCUMENT 1 " + last.value(), "UPLOAD 1 " + upload.upload().value()),
                heard(user, (tx, vault) -> rows.delete(tx, vault, last)));
    }

    /** Nothing changes, so nobody hears an ID of the other user. */
    @Test
    void aDeletionOfAnotherUserSaysNothing() {
        Rows upload = TestUploads.add(users, user, 1);

        assertEquals(
                List.of(),
                heard(
                        users.add(),
                        (tx, vault) -> {
                            rows.delete(tx, vault, upload.upload());
                            rows.delete(tx, vault, upload.documents().getFirst());
                        }));
    }

    /** The changes of one transaction, each as "kind version id". */
    private List<String> heard(String sub, Step step) {
        List<String> heard = new ArrayList<>();
        ChangeSink sink =
                new ChangeSink() {
                    @Override
                    public void add(String owner, List<RecordChange> changes) {
                        assertEquals(sub, owner);
                        changes.forEach(change ->
                                heard.add(
                                        "%s %d %s"
                                                .formatted(
                                                        change.kind(),
                                                        change.version(),
                                                        change.id())));
                    }

                    @Override
                    public void lose(String owner) {
                        heard.add("lost");
                    }
                };
        connection
                .of(() -> sub, sink)
                .asUser(tx -> {
                    step.in(tx, TestVaults.mine(tx));
                    return true;
                });
        return heard;
    }
}
