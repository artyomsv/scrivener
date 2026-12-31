package docvault.service.document;

import static docvault.service.document.DocumentDeletionTest.assertGone;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.content.TestValueSet;
import docvault.service.db.Orphans;
import docvault.service.db.PoolSettings;
import docvault.service.db.Sql;
import docvault.service.deletion.DeletionRound;
import docvault.service.deletion.DeletionSteps;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.storage.ObjectName;
import docvault.service.storage.TestStorage;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A deletion over HTTP takes the values and the file along, and nothing of another upload. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-10", "FR-32", "NFR-55"})
class DeletedFileTest {

    private static final String VALUES = "SELECT count(*) FROM vault.value_set";

    private static TestUsers users;

    @Inject Sql sql;
    @Inject DeletionSteps steps;
    @Inject OpenVaults vaults;
    @Inject ValueSets values;
    @Inject TestStorage storage;

    private String sub;
    private UploadCall browser;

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
        browser = new UploadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theValuesAndTheFileGo(boolean isUpload) throws Exception {
        String gone = storedWithValues();
        String stays = storedWithValues();
        ObjectName file = UploadRows.fileName(users, sub, gone);
        ObjectName other = UploadRows.fileName(users, sub, stays);
        assertEquals(List.of("4"), ask(VALUES));
        assertEquals(List.of(), Orphans.in(this::ask));

        assertGone(
                isUpload
                        ? browser.deleteUpload(gone, 2, 1)
                        : browser.deleteDocument(documentOf(gone), 1, true));

        assertEquals(List.of("2"), ask(VALUES));
        assertEquals(List.of(), Orphans.in(this::ask));
        assertTrue(storage.memory.files.containsKey(file), "the round has not come yet");

        DeletionRound.run(sql, steps);

        assertFalse(storage.memory.files.containsKey(file));
        assertTrue(storage.memory.files.containsKey(other));
        assertEquals(List.of(), Orphans.in(this::ask));
    }

    /** No path writes values yet, so this uses the class that the paths will use. */
    private String storedWithValues() throws Exception {
        String upload = browser.stored();
        DocumentId document = new DocumentId(UUID.fromString(documentOf(upload)));
        VaultRef vault = users.asUser(sub, TestVaults::mine);
        vaults.withVault(
                vault.id(),
                (tx, ref, open) -> {
                    values.add(tx, ref, open, 1, TestValueSet.of(document, TestValueSet.CONTENT));
                    values.add(tx, ref, open, 2, TestValueSet.of(document, TestValueSet.NEXT));
                    return document;
                });
        return upload;
    }

    private String documentOf(String upload) {
        return UploadRows.documentOf(users, sub, upload);
    }

    private List<String> ask(String question) {
        return users.asUser(sub, tx -> Orphans.ask(tx, question));
    }
}
