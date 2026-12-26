package docvault.service.period;

import static docvault.service.period.FilingCall.answer;
import static docvault.service.period.FilingCall.assertRefused;
import static docvault.service.period.FilingCall.money;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestUsers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.RowLocks;
import docvault.service.db.Work;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.period.dao.PeriodDao;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.TestUnlock;
import docvault.service.vault.dao.TestVaults;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Requests for one return at the same time, in a known order. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-80", "NFR-12"})
class FilingTogetherTest {

    private static final Duration LIMIT = Duration.ofSeconds(30);
    private static final String LOCK = "SELECT id::text FROM vault.filing FOR UPDATE";

    /** Returns, data keys of records and request keys. The vault has an own data key. */
    private static final String LEFT =
            """
            SELECT concat_ws(' ', (SELECT count(*) FROM vault.filing),
                             (SELECT count(*) FROM vault.data_key
                               WHERE record_type <> 'vault'),
                             (SELECT count(*) FROM vault.idempotency_key))
            """;

    private static TestUsers users;

    @Inject OpenVaults vaults;

    private String sub;
    private FilingCall browser;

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
        browser = new FilingCall(TestUnlock.openNew(users, sub));
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    /** Both requests have read the version 1 before one of them can write. */
    @Test
    void ofTwoChangesOfOneVersionOneIsAConflict() throws Exception {
        UUID id = users.asUser(sub, TestPeriods::addFiling).value();
        JsonObject one = money(ReadingPack.OWN_AMOUNT, "0.00");
        JsonObject two = money(ReadingPack.OWN_AMOUNT, "0.01");

        List<HttpResponse<String>> answers =
                allWaitFor(
                        tx -> tx.list(LOCK, Binder.NONE, row -> row.getString(1)),
                        List.of(() -> browser.set(id, 1, one), () -> browser.set(id, 1, two)));

        boolean isFirst = answers.getFirst().statusCode() == 200;
        JsonObject written = answer(200, isFirst ? answers.getFirst() : answers.getLast());
        assertRefused(409, "version_conflict", isFirst ? answers.getLast() : answers.getFirst());
        assertEquals(new JsonArray().add(isFirst ? one : two), written.getJsonArray("entries"));
        assertEquals(2, written.getInteger("version"));
        assertEquals(written, answer(200, browser.get(id)));
    }

    /** The request sees the period, but its deletion ends first. */
    @Test
    void aPeriodThatGoesAtTheSameTimeIsNotFound() throws Exception {
        PeriodId period = users.asUser(sub, TestPeriods::add);
        PeriodDeletion deletion = new PeriodDeletion(new PeriodDao(), TestDataKeys.create());

        List<HttpResponse<String>> answers =
                allWaitFor(
                        tx -> deletion.delete(tx, TestVaults.mine(tx), period),
                        List.of(() -> browser.create(period, UUID.randomUUID())));

        assertRefused(404, "not_found", answers.getFirst());
        assertEquals(List.of("0 0 0"), left());
    }

    private List<String> left() {
        return users.asUser(sub, tx -> tx.list(LEFT, Binder.NONE, row -> row.getString(1)));
    }

    /** The first work is done, but it is committed only when all requests wait for it. */
    private List<HttpResponse<String>> allWaitFor(
            Work<?> first, List<Callable<HttpResponse<String>>> requests) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(requests.size())) {
            List<Future<HttpResponse<String>>> sent =
                    users.asUser(
                            sub,
                            tx -> {
                                first.in(tx);
                                List<Future<HttpResponse<String>>> started = new ArrayList<>();
                                for (Callable<HttpResponse<String>> request : requests) {
                                    started.add(threads.submit(request));
                                }
                                waitUntilSoManyWait(requests.size());
                                return started;
                            });
            List<HttpResponse<String>> answers = new ArrayList<>();
            for (Future<HttpResponse<String>> answer : sent) {
                answers.add(answer.get());
            }
            return answers;
        }
    }

    /** Each question runs a program in the container of the database, so this is no busy loop. */
    private static void waitUntilSoManyWait(int number) {
        Instant end = Instant.now().plus(LIMIT);
        try {
            while (RowLocks.waiting() < number) {
                assertTrue(Instant.now().isBefore(end), "not all requests wait");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
