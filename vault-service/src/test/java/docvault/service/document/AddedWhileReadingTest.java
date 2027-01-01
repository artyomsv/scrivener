package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** An upload comes in between the two statements of the list of uploads. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-35")
class AddedWhileReadingTest {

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

    /** Else it would be there without its document, as if it had none. */
    @Test
    void anUploadThatComesInBetweenIsNotInTheList() {
        Ids stays = users.asUser(sub, DocumentRows::add);
        AddingDao documents = new AddingDao();
        UploadViews views = new UploadViews(records, new UploadDao(), documents);
        VaultRef vault = users.asUser(sub, TestVaults::mine);

        List<UploadView> seen =
                vaults.withVault(vault.id(), (tx, ref, open) -> views.unfinished(tx, ref, open));

        assertEquals(1, documents.added);
        assertEquals(List.of(stays.upload()), seen.stream().map(UploadView::id).toList());
        assertEquals(List.of(stays.document()), seen.getFirst().documentIds());
    }

    /** Adds an upload with its document just after the list has read the documents. */
    private static final class AddingDao extends DocumentDao {

        private int added;

        @Override
        public Map<UploadId, List<UUID>> idsByUpload(Tx tx, VaultRef vault) {
            Map<UploadId, List<UUID>> ids = super.idsByUpload(tx, vault);
            DocumentRows.add(tx);
            added++;
            return ids;
        }
    }
}
