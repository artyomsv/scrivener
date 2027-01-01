package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.content.TestValueSet;
import docvault.service.db.PoolSettings;
import docvault.service.db.Sql;
import docvault.service.deletion.DeletionRound;
import docvault.service.deletion.DeletionSteps;
import docvault.service.deletion.DeletionTarget;
import docvault.service.deletion.Deletions;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.document.DocumentId;
import docvault.service.document.DocumentRows;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.UploadRows;
import docvault.service.document.ValueSets;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.period.FilingId;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A person works while the batches of a key change run (docs/spec/02, section 13.6), and planned
 * deletions come due. Each one deletes a data key of the old epoch or adds one of the new epoch.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "NFR-55"})
class KeyChangeTrafficTest {

    private static final int ROUNDS = 5;
    private static final int YEARS = 600;

    /** So the batches take longer than all requests. */
    private static final int SMALL = docvault.service.log.Trial.is(13) ? 500 : 1;

    private static final int MOST_TRIES = 200;

    private static final String ALL_ROWS = "SELECT count(*) FROM vault.data_key";
    private static final String OLD_ROWS = ALL_ROWS + " WHERE epoch = 1";

    /** Only the batches count here. */
    private static final String DONE_ROWS = "SELECT done_rows FROM vault.key_change";

    private static final long LONG_SECONDS = 60;

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject TestKeyChange work;
    @Inject Sql sql;
    @Inject DeletionSteps deletions;
    @Inject ValueSets values;

    private final List<UUID> uploads = new ArrayList<>();
    private final List<Ids> renamed = new ArrayList<>();
    private final List<Ids> deleted = new ArrayList<>();
    private final List<Ids> planned = new ArrayList<>();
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
                        planned.add(DocumentRows.add(tx));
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
        List<JsonObject> lines =
                new ArrayList<>(LogLines.ofRequests(() -> UnlockUsers.done(this::workBeside)));
        lines.addAll(work.finish(user));

        assertEquals(List.of(), TestKeyChange.codesOf("security_alarm", lines));
        assertEquals(List.of(), TestKeyChange.codesOf("key_change_step_failed", lines));
        assertEquals(0, TestKeyChange.oldKeys(user));
        assertEquals(number(ALL_ROWS), work.openKeys(user).size());
        assertEquals(ROUNDS, number("SELECT count(*) FROM vault.value_set"));
    }

    private boolean workBeside() throws Exception {
        KeyChangeRun worker = work.worker(SMALL);
        VaultId vault = user.vault().id();
        worker.add(vault);
        AtomicBoolean isEnough = new AtomicBoolean();
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<?> batches =
                    thread.submit(() -> {
                        while (!isEnough.get() && worker.queue().waitOf(vault).isPresent()) {
                            TestKeyChange.step(worker, vault);
                        }
                        return true;
                    });
            try {
                for (int round = 0; round < ROUNDS; round++) {
                    long before = number(DONE_ROWS);
                    oneRound(round);
                    assertTrue(number(DONE_ROWS) > before, "no batch ran beside round " + round);
                    assertTrue(number(OLD_ROWS) > 0, "the batches ended before round " + round);
                }
            } finally {
                isEnough.set(true);
            }
            batches.get(LONG_SECONDS, TimeUnit.SECONDS);
        }
        return true;
    }

    private long number(String question) {
        return Long.parseLong(user.texts(question).getFirst());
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
        addValues(new DocumentId(renamed.get(round).document()));
        deletePlanned(planned.get(round).document());
    }

    /** No path writes values yet, so this uses the class that the paths will use. */
    private void addValues(DocumentId document) {
        vaults.withVault(
                user.vault().id(),
                (tx, ref, open) -> {
                    values.add(tx, ref, open, 1, TestValueSet.of(document, TestValueSet.CONTENT));
                    return document;
                });
    }

    /** With a busy vault the task waits for the next round. */
    private void deletePlanned(UUID document) {
        users.users.connection.asUser(
                user.sub,
                tx -> {
                    new Deletions(new DeletionTaskDao())
                            .plan(
                                    tx,
                                    TestVaults.mine(tx),
                                    DeletionTarget.DOCUMENT,
                                    document,
                                    Duration.ZERO);
                    return document;
                });
        String row = "SELECT id::text FROM vault.document WHERE id = '%s'".formatted(document);
        for (int tries = 0; !user.texts(row).isEmpty(); tries++) {
            assertTrue(tries < MOST_TRIES, "the planned deletion never comes to its turn");
            DeletionRound.run(sql, deletions);
        }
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
