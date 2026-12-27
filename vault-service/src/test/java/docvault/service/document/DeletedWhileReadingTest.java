package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.PageParams;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** An upload goes away between the two statements of the list of documents. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-35")
class DeletedWhileReadingTest {

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject LockedRecords records;

    private String sub;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new TestUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void openTheVault() throws Exception {
        sub = users.add();
        TestUnlock.openNew(users, sub);
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @Test
    void itsDocumentIsNotInTheListAndNotDamaged() {
        Ids stays = users.asUser(sub, DocumentRows::add);
        Ids goes = users.asUser(sub, DocumentRows::add);
        DocumentViews views =
                new DocumentViews(
                        records, new DocumentDao(), new DeletingDao(new UploadId(goes.upload())));
        VaultRef vault = users.asUser(sub, TestVaults::mine);

        List<DocumentView> seen = new ArrayList<>();
        List<String> events =
                LogLines.ofRequests(() ->
                                seen.addAll(
                                        vaults.withVault(
                                                vault.id(),
                                                (tx, ref, open) ->
                                                        views.page(
                                                                tx,
                                                                ref,
                                                                open,
                                                                new PageParams(0, 50)))))
                        .stream()
                        .map(line -> line.getString("event"))
                        .filter("record_content_damaged"::equals)
                        .toList();

        List<UUID> ids = seen.stream().map(DocumentView::id).toList();
        assertEquals(List.of(stays.document()), ids);
        assertEquals(List.of(), events);
    }

    /** Deletes one upload just before the list reads the uploads of its documents. */
    private static final class DeletingDao extends UploadDao {

        private final UploadId goes;

        DeletingDao(UploadId goes) {
            this.goes = goes;
        }

        @Override
        public List<LockedUpload> some(Tx tx, VaultRef vault, List<UploadId> ids) {
            delete(tx, vault, goes);
            return super.some(tx, vault, ids);
        }
    }
}
