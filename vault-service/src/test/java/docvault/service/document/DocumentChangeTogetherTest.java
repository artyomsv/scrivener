package docvault.service.document;

import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A new name for a document while another transaction changes the same vault or document. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-35", "NFR-12"})
class DocumentChangeTogetherTest {

    private static final String KEY_VERSIONS =
            "SELECT version::text FROM vault.data_key WHERE record_type = 'document'";

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private ReadCall browser;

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
        browser = new ReadCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /**
     * A key change holds the vault and then takes the documents, so the two never wait in a circle.
     */
    @Test
    void theChangeWaitsForTheVaultBeforeItHoldsTheDocument() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);
        HttpResponse<String> answer;
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<HttpResponse<String>> sent =
                    users.asUser(
                            sub,
                            tx -> {
                                lock(tx, "vault.vault FOR NO KEY UPDATE");
                                Future<HttpResponse<String>> request =
                                        thread.submit(() -> change(ids, 1, "TEST-new"));
                                RowLocks.untilOneWaits();
                                lock(tx, "vault.document FOR UPDATE NOWAIT");
                                return request;
                            });
            answer = sent.get();
        }

        assertEquals("TEST-new", answer(200, answer).getString("name"));
    }

    private static void lock(Tx tx, String rows) {
        String sql = "SELECT id::text FROM " + rows;
        assertEquals(1, tx.list(sql, Binder.NONE, row -> row.getString(1)).size());
    }

    /** Both requests are there before one of them can write. */
    @Test
    void ofTwoChangesAtTheSameTimeOneIsAConflict() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        tx -> 0,
                        List.of(() -> change(ids, 1, "TEST-a"), () -> change(ids, 1, "TEST-b")));

        boolean isFirst = answers.getFirst().statusCode() == 200;
        JsonObject written = answer(200, isFirst ? answers.getFirst() : answers.getLast());
        assertRefused(409, "version_conflict", isFirst ? answers.getLast() : answers.getFirst());
        assertEquals(isFirst ? "TEST-a" : "TEST-b", written.getString("name"));
        assertEquals(written, answer(200, browser.document(ids.document())));
        assertEquals(List.of("2"), keyVersions());
    }

    /** The new data key would be under the old vault key, and nobody could open the document. */
    @Test
    void aNewKeyOfTheVaultRefusesTheChangeThatWaited() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        HeldVault::changeTheKey,
                        List.of(() -> change(ids, 1, "TEST-new")));

        assertRefused(423, "vault_locked", answers.getFirst());
        assertEquals(List.of("1"), keyVersions());
    }

    @Test
    void aDocumentThatGoesAtTheSameTimeIsNotFound() throws Exception {
        Ids ids = users.asUser(sub, DocumentRows::add);

        List<HttpResponse<String>> answers =
                HeldVault.send(
                        users,
                        sub,
                        tx -> delete(tx, ids),
                        List.of(() -> change(ids, 1, "TEST-new")));

        assertRefused(404, "not_found", answers.getFirst());
        assertEquals(List.of(), stored());
    }

    private static int delete(Tx tx, Ids ids) {
        String key = "DELETE FROM vault.data_key WHERE record_id = '%s'".formatted(ids.document());
        String row = "DELETE FROM vault.document WHERE id = '%s'".formatted(ids.document());
        return tx.update(key, Binder.NONE) + tx.update(row, Binder.NONE);
    }

    private HttpResponse<String> change(Ids ids, int version, String name) throws Exception {
        return browser.change(ids.document(), body(version, name));
    }

    private static String body(int version, String name) {
        return new JsonObject().put("version", version).put("name", name).encode();
    }

    private List<String> stored() {
        return users.asUser(sub, DocumentRows::stored);
    }

    private List<String> keyVersions() {
        return FilledVault.rows(users, sub, KEY_VERSIONS);
    }
}
