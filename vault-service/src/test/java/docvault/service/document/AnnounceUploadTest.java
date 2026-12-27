package docvault.service.document;

import static docvault.service.document.UploadCall.PDF;
import static docvault.service.document.UploadCall.answer;
import static docvault.service.document.UploadCall.assertRefused;
import static docvault.service.document.UploadCall.file;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.TestPlans;
import docvault.service.ops.TestCertificate;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** POST /api/uploads with a real login, an open vault and the real database. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-20", "NFR-24"})
class AnnounceUploadTest {

    /** The planned deletion with the seconds until its time. */
    private static final String PLANS =
            """
            SELECT concat_ws(' ', target_type, target_id, step, state,
                             extract(epoch FROM due_at - created_at)::int)
              FROM vault.deletion_task
            """;

    private static final String UPLOADS = "SELECT id::text FROM vault.upload";

    private static final String STATES =
            "SELECT step || ' ' || state FROM vault.deletion_task ORDER BY state";

    private static TestUsers users;

    @Inject OpenVaults vaults;
    @Inject TestPlans deletions;
    @Inject RowDeletion rows;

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

    @Test
    void anAnnouncedFileWaitsForItsContentAndHasAPlannedDeletion() throws Exception {
        JsonObject made =
                answer(201, browser.announce(file("C:\\TEST-a\\TEST-\u202eletter.pdf", 7, PDF)));

        String id = made.getString("id");
        Instant.parse((String) made.remove("createdAt"));
        assertEquals(
                new JsonObject()
                        .put("id", UUID.fromString(id).toString())
                        .put("version", 1)
                        .put("name", "TEST-letter.pdf")
                        .put("mediaType", PDF)
                        .put("sizeBytes", 7)
                        .put("readingState", "RECEIVING")
                        .put("documentIds", new JsonArray()),
                made);
        assertEquals("1 1 1 1", counts());
        assertEquals(
                List.of("UPLOAD " + id + " NEW PLANNED 3600"), FilledVault.rows(users, sub, PLANS));
    }

    /** The same file and the same key, so only the person makes the difference. */
    @Test
    void eachPersonGetsTheOwnUpload() throws Exception {
        String other = users.add();
        UploadCall browserOfOther = new UploadCall(TestUnlock.openNew(users, other));
        UUID key = UUID.randomUUID();
        String body = file("TEST-letter.pdf", 1, PDF).encode();

        String own = idOf(browser.announce(body, key));
        String ofOther = idOf(browserOfOther.announce(body, key));
        String second = idOf(browser.announce());

        assertEquals(Set.of(own, second), Set.copyOf(FilledVault.rows(users, sub, UPLOADS)));
        assertEquals(List.of(ofOther), FilledVault.rows(users, other, UPLOADS));
    }

    private static String idOf(HttpResponse<String> answer) {
        return answer(201, answer).getString("id");
    }

    @Test
    void theSameKeyTwiceMakesOneUpload() throws Exception {
        UUID key = UUID.randomUUID();
        String body = file("TEST-letter.pdf", 1, PDF).encode();
        JsonObject first = answer(201, browser.announce(body, key));

        assertEquals(first, answer(201, browser.announce(body, key)));
        String other = file("TEST-letter.pdf", 2, PDF).encode();
        assertRefused(409, "idempotency_conflict", browser.announce(other, key));

        assertEquals("1 1 1 1", counts());
    }

    /** The fault comes after the last row is written. The next try with the same key is new. */
    @Test
    void aFaultInTheLastStepLeavesNothing() throws Exception {
        UUID key = UUID.randomUUID();
        String body = file("TEST-letter.pdf", 1, PDF).encode();
        deletions.failOnce();

        assertRefused(500, "internal_error", browser.announce(body, key));
        assertEquals("0 0 0 0", counts());

        answer(201, browser.announce(body, key));
        assertEquals("1 1 1 1", counts());
    }

    @ParameterizedTest
    @CsvSource({
        "{}, 'mediaType required, name required, sizeBytes required'",
        "'{\"name\": \"\", \"sizeBytes\": 0, \"mediaType\": \"\"}', sizeBytes too_small",
        "'{\"name\": \"\", \"sizeBytes\": -1, \"mediaType\": \"\"}', sizeBytes too_small"
    })
    void aWrongFieldIsNamed(String body, String fields) throws Exception {
        JsonObject refused =
                assertRefused(400, "invalid_field", browser.announce(body, UUID.randomUUID()));

        List<String> named =
                refused.getJsonArray("fields").stream()
                        .map(JsonObject.class::cast)
                        .map(field -> field.getString("name") + " " + field.getString("code"))
                        .sorted()
                        .toList();
        assertEquals(fields, String.join(", ", named));
        assertEquals("0 0 0 0", counts());
    }

    @ParameterizedTest
    @CsvSource({
        "image/jpeg, 201",
        "image/png, 201",
        "image/heic, 422",
        "APPLICATION/PDF, 422",
        "'', 422"
    })
    void onlyThreeTypesArePermitted(String type, int status) throws Exception {
        JsonObject body = answer(status, browser.announce(file("TEST-photo", 1, type)));

        assertEquals(status == 201 ? null : "file_type_refused", body.getString("code"));
        assertEquals(status == 201 ? "1 1 1 1" : "0 0 0 0", counts());
    }

    @Test
    void aLockedVaultAndAnUnfinishedSetUpAreRefused() throws Exception {
        users.asUser(sub, tx -> tx.update("UPDATE vault.vault SET state = 'SETUP'", Binder.NONE));
        assertRefused(409, "vault_setup_incomplete", browser.announce());

        users.asUser(sub, tx -> tx.update("UPDATE vault.vault SET state = 'ACTIVE'", Binder.NONE));
        TestUnlock.forget(browser.browser());
        assertRefused(423, "vault_locked", browser.announce());

        assertEquals("0 0 0 0", counts());
    }

    /** The plan ends, and the deletion that runs now is the only one that is left. */
    @Test
    void aUserCanDeleteAnUploadWithoutContent() throws Exception {
        UUID key = UUID.randomUUID();
        String body = file("TEST-letter.pdf", 1, PDF).encode();
        UUID id = UUID.fromString(answer(201, browser.announce(body, key)).getString("id"));

        users.asUser(
                sub,
                tx -> {
                    VaultRef vault = TestVaults.mine(tx);
                    rows.delete(tx, vault, new UploadId(id));
                    deletions.rowsGo(tx, vault, DeletionTarget.UPLOAD, id);
                    return true;
                });

        assertEquals("0 0 0 1", counts());
        assertEquals(
                List.of("NEW CANCELLED", "ROWS RUNNING"), FilledVault.rows(users, sub, STATES));
        assertRefused(404, "not_found", browser.announce(body, key));
    }

    private String counts() {
        return FilledVault.counts(users, sub);
    }
}
