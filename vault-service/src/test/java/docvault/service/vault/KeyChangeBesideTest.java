package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.db.Tx;
import docvault.service.ops.TestCertificate;
import docvault.service.period.TestPeriods;
import docvault.service.session.OpenVaults;
import docvault.service.session.TestPlaces;
import docvault.service.vault.UnlockUsers.User;
import docvault.service.vault.dao.VaultDao;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Others write at the moment of a batch (docs/spec/02, section 13.6). A deletion, the end of an
 * upload and a new value all lock the row of the vault first and then change data keys.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-03", "FR-17"})
class KeyChangeBesideTest {

    private static final long LONG_SECONDS = 30;
    private static final int MANY = 1200;

    /** Who saves gives up after this time (docs/spec/02, section 2). */
    private static final Duration MOST_TIME = Duration.ofSeconds(5);

    private static final String DELETE =
            """
            DELETE FROM vault.data_key
             WHERE id = (SELECT id FROM vault.data_key WHERE record_type = 'period'
                          ORDER BY id LIMIT 1)
            """;

    private static final String TOUCH =
            """
            UPDATE vault.data_key SET version = version
             WHERE id = (SELECT id FROM vault.data_key WHERE record_type = 'period'
                          ORDER BY id LIMIT 1)
            """;

    /** It fails when the batch has one of them: then PostgreSQL would have to stop one. */
    private static final String ALL_KEYS = "SELECT id FROM vault.data_key FOR UPDATE NOWAIT";

    private static KeyChangeUsers users;

    @Inject OpenVaults vaults;
    @Inject TestKeyChange work;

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
    void openAVault() throws Exception {
        user = users.open();
    }

    @AfterEach
    void closeTheVaults() {
        TestPlaces.free(vaults);
    }

    private void addPeriods(int number) {
        users.users.connection.asUser(
                user.sub,
                tx -> {
                    for (int count = 0; count < number; count++) {
                        TestPeriods.add(tx);
                    }
                    return true;
                });
    }

    /**
     * The batch waits for the row of the vault and holds no data key. Else each of the two would
     * wait for the other one, and PostgreSQL would stop one of them.
     */
    @ParameterizedTest
    @ValueSource(strings = {DELETE, TOUCH})
    void aBatchWaitsBeforeItLocksADataKey(String write) throws Exception {
        addPeriods(3);
        users.replaceTheCodeWithALabel(user);
        KeyChangeRun worker = work.worker(KeyChangeEnd.MOST_ROWS);
        TestKeyChange.step(worker, user);
        VaultId vault = user.vault().id();
        AtomicInteger tries = new AtomicInteger();
        AtomicReference<Future<?>> batch = new AtomicReference<>();

        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            users.users.connection.asUser(
                    user.sub,
                    tx -> {
                        tries.incrementAndGet();
                        assertTrue(new VaultDao().lockMyRow(tx).isPresent());
                        if (batch.get() == null) {
                            batch.set(thread.submit(() -> TestKeyChange.step(worker, vault)));
                            waitUntilOneWaits();
                        }
                        assertEquals(5, tx.list(ALL_KEYS, Binder.NONE, row -> 1).size());
                        return changeOne(tx, write);
                    });
            batch.get().get(LONG_SECONDS, TimeUnit.SECONDS);
        }

        assertEquals(1, tries.get(), "PostgreSQL stopped the other one");
        int left = write.equals(DELETE) ? 3 : 4;
        assertEquals(List.of("RELOCKING " + left + " of 4"), TestKeyChange.state(user));
        TestKeyChange.finish(worker, user);
        assertEquals(List.of("DONE " + left + " of 4"), TestKeyChange.state(user));
        assertEquals(left + 1, work.openKeys(user).size());
    }

    private static int changeOne(Tx tx, String write) {
        int changed = tx.update(write, Binder.NONE);
        assertEquals(1, changed);
        return changed;
    }

    private static void waitUntilOneWaits() {
        UnlockUsers.done(() -> {
            BetweenCheckAndWrite.waitUntilOneWaits();
            return true;
        });
    }

    /** Each step is shorter than the time that a person who saves waits. */
    @Test
    void manyRowsGetTheNewKeyInShortSteps() throws Exception {
        addPeriods(MANY);
        users.replaceTheCode(user);

        List<JsonObject> lines = work.finish(user);

        assertEquals(List.of("DONE %d of %d".formatted(MANY, MANY)), TestKeyChange.state(user));
        assertEquals(MANY + 1, work.openKeys(user).size());
        List<JsonObject> steps =
                lines.stream()
                        .filter(line -> "key_change_step_ended".equals(line.getString("event")))
                        .toList();
        long longest = steps.stream().mapToLong(line -> line.getLong("durationMs")).max().orElse(0);
        assertTrue(longest < MOST_TIME.toMillis(), "the longest step took ms: " + longest);
        int most = steps.stream().mapToInt(line -> line.getInteger("count")).max().orElse(0);
        assertTrue(most > KeyChangeMemory.FIRST_SIZE, "the size never grows: " + most);
        assertTrue(most <= KeyChangeEnd.MOST_ROWS, "too many rows: " + most);
    }
}
