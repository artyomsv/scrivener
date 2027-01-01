package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.UploadRows;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.period.FilingId;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A person works while the batches of a key change run (docs/spec/02, section 13.6). Each request
 * deletes a data key of the old epoch or adds one of the new epoch.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-55"})
class KeyChangeTrafficTest {

    private static final int ROUNDS = 5;
    private static final int YEARS = 600;

    /** So the batches take longer than the first requests. */
    private static final int SMALL = 5;

    private static final long LONG_SECONDS = 60;

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject TestKeyChange work;

    private final List<UUID> uploads = new ArrayList<>();
    private final List<Ids> renamed = new ArrayList<>();
    private final List<Ids> deleted = new ArrayList<>();
    private FilingId filing;
    private User user;

    @BeforeAll
    static void connectToTheDatabase() {
        users = new KeyChangeUsers();
    }

    @AfterAll
    static void deleteTheUsers() {
        users.close();
    }

    @BeforeEach
    void changeTheKeyOfAVaultWithRecords() throws Exception {
        user = users.open();
        users.users.connection.asUser(
                user.sub,
                tx -> {
                    for (int year = 0; year < YEARS; year++) {
                        TestPeriods.add(tx);
                    }
                    for (int round = 0; round < ROUNDS; round++) {
                        uploads.add(UploadRows.announce(tx));
                        renamed.add(DocumentRows.add(tx));
                        deleted.add(DocumentRows.add(tx));
                    }
                    filing = TestPeriods.addFiling(tx);
                    return true;
                });
        users.replaceTheCodeWithALabel(user);
    }

    @AfterEach
    void closeTheVaults() {
        KeyChangeUsers.switchOn();
        TestPlaces.free(vaults);
    }

    @Test
    void eachRequestBesideTheBatchesWorksAndNothingIsLost() {
        List<JsonObject> lines = LogLines.ofRequests(() -> UnlockUsers.done(this::workBeside));

        assertEquals(List.of(), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of(), TestKeyChange.codesOf("key_change_step_failed", lines));
        assertEquals(0, TestKeyChange.oldKeys(user));
        int keys = Integer.parseInt(user.texts("SELECT count(*) FROM vault.data_key").getFirst());
        assertEquals(keys, work.openKeys(user).size());
    }

    private boolean workBeside() throws Exception {
        KeyChangeRun worker = work.worker(SMALL);
        VaultId vault = user.vault().id();
        worker.add(vault);
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<?> batches =
                    thread.submit(() -> {
                        while (worker.queue().waitOf(vault).isPresent()) {
                            TestKeyChange.step(worker, vault);
                        }
                        return true;
                    });
            for (int round = 0; round < ROUNDS; round++) {
                oneRound(round);
                assertFalse(round == 0 && batches.isDone(), "the batches were too fast");
            }
            batches.get(LONG_SECONDS, TimeUnit.SECONDS);
        }
        return true;
    }

    private void oneRound(int round) throws Exception {
        String content = "/api/uploads/" + uploads.get(round) + "/content";
        assertStatus(200, send("PUT", content, UploadRows.CONTENT, "application/octet-stream"));
        assertStatus(
                200,
                json(
                        "/api/documents/" + renamed.get(round).document(),
                        new JsonObject().put("version", 1).put("name", "TEST-new")));
        String last = "/api/documents/" + deleted.get(round).document() + "?version=1&last=true";
        assertStatus(204, send("DELETE", last, "", "application/json"));
        assertStatus(200, json("/api/filings/" + filing.value(), entry(round + 1)));
    }

    private static JsonObject entry(int version) {
        JsonObject amount = new JsonObject().put("amount", "0.01").put("currency", "CHF");
        JsonObject entry =
                new JsonObject().put("fieldId", ReadingPack.OWN_AMOUNT).put("amount", amount);
        return new JsonObject().put("version", version).put("set", List.of(entry));
    }

    private HttpResponse<String> json(String path, JsonObject body) throws Exception {
        return send("PATCH", path, body.encode(), "application/json");
    }

    private HttpResponse<String> send(String method, String path, String body, String type)
            throws Exception {
        return user.browser
                .browser()
                .send(
                        method,
                        path,
                        body,
                        "X-Docvault-Request",
                        "1",
                        "Origin",
                        "https://localhost:8443",
                        "Content-Type",
                        type);
    }

    private static void assertStatus(int status, HttpResponse<String> answer) {
        assertEquals(status, answer.statusCode(), answer::body);
    }
}
