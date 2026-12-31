package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.InstanceLock.Answer;
import docvault.service.db.PoolsTest.TestConfig;
import docvault.service.db.PoolsTest.TestLogin;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import docvault.service.storage.TestObjectStore;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * T-OPS-01: only one instance works. It has its own database, because the service of another test
 * can hold the lock of the shared one.
 */
@Covers("NFR-61")
class InstanceLockTest {

    @TempDir static Path folder;

    private static final TestCertificate CERTIFICATE = new TestCertificate();
    private static final PoolSettings POOLS = new PoolSettings();

    /** An event of the lock, with its code when it has one. */
    private static final Pattern LOCK_LINE =
            Pattern.compile("\"event\":\"instance_lock_\\w+\"(,\"failureCode\":\"\\w+\")?");

    private static TestDatabase database;
    private static Map<String, String> pools;
    private static Map<String, String> certificate;

    @BeforeAll
    static void prepareDatabase() throws IOException {
        database = TestDatabase.start();
        Path password = folder.resolve("password");
        assertEquals(0, Migrate.run(MigratedDatabase.environment(database, password)));
        pools = POOLS.forDatabase(database);
        certificate = CERTIFICATE.start();
    }

    @AfterAll
    static void stopDatabase() throws IOException {
        database.close();
        POOLS.stop();
        CERTIFICATE.stop();
    }

    @Test
    void theLockBelongsToOneConnectionUntilItEnds() throws Exception {
        InstanceLock first = lock();
        InstanceLock second = lock();
        try {
            assertEquals(Answer.HELD, first.ask());
            assertEquals(Answer.HELD, first.ask());
            assertEquals(Answer.OTHER_INSTANCE, second.ask());

            assertEquals("1", breakTheConnection(database));
            waitUntilFree();
            assertEquals(Answer.NO_ANSWER, first.ask());
            assertEquals(Answer.HELD, second.ask());
            assertEquals(Answer.OTHER_INSTANCE, first.ask());

            second.release();
            waitUntilFree();
            assertEquals(Answer.HELD, first.ask());
        } finally {
            first.release();
            second.release();
        }
    }

    @Test
    void aServerThatRefusesTheLoginGivesNoAnswer() throws IOException {
        Path wrong = Files.writeString(folder.resolve("wrong"), "TEST-password");
        TestLogin login = PoolsTest.login(pools, "worker");
        TestLogin refused = new TestLogin(login.url(), login.ca(), wrong);

        assertEquals(Answer.NO_ANSWER, new InstanceLock(new TestConfig(refused, refused)).ask());
    }

    /**
     * The lines are read after the end of each instance. Docker brings them from the container to
     * the file, and an answer over the network can be faster. At the end, all of them are there.
     */
    @Test
    void aSecondInstanceWaitsAndIsReadyAfterTheEndOfTheFirst() throws Exception {
        HttpClient client = TestCertificate.clientFor(CERTIFICATE.certificate());
        Map<String, String> one = environment();
        Map<String, String> two = environment();

        try (TestObjectStore storage = TestObjectStore.start();
                BuiltService first = BuiltService.start(with(storage, one))) {
            first.waitFor(client, health(one, "ready"), 200);
            try (BuiltService second = BuiltService.start(with(storage, two))) {
                second.waitFor(client, health(two, "live"), 200);
                second.waitFor(client, health(two, "ready"), 503);

                first.askToStop();
                first.exitCode();
                assertTrue(
                        first.output().contains("\"event\":\"service_started\""),
                        first.allOutput());
                assertFalse(first.output().contains("instance_lock_"), first.allOutput());

                second.waitFor(client, health(two, "ready"), 200);
                second.askToStop();
                second.exitCode();
                assertEquals(
                        List.of(
                                "\"event\":\"instance_lock_waits\",\"failureCode\":\"second_instance\"",
                                "\"event\":\"instance_lock_taken\""),
                        LOCK_LINE
                                .matcher(second.output())
                                .results()
                                .map(MatchResult::group)
                                .toList(),
                        second.allOutput());
            }
        }
    }

    /** The answer is the number of connections with an advisory lock. */
    static String breakTheConnection(TestDatabase database)
            throws IOException, InterruptedException {
        return database.asSuperuser(
                "SELECT count(pg_terminate_backend(pid)) FROM pg_locks"
                        + " WHERE locktype = 'advisory' AND granted");
    }

    /** The server needs a moment to see the end of a connection, also of an earlier test. */
    @BeforeEach
    void waitUntilFree() throws IOException, InterruptedException {
        for (int round = 0; round < 50; round++) {
            String locks = "SELECT count(*) FROM pg_locks WHERE locktype = 'advisory'";
            if (database.asSuperuser(locks).equals("0")) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("The server still holds the lock");
    }

    private static InstanceLock lock() {
        TestLogin worker = PoolsTest.login(pools, "worker");
        return new InstanceLock(new TestConfig(worker, worker));
    }

    private static Map<String, String> environment() {
        Map<String, String> environment =
                new HashMap<>(BuiltService.environment(certificate, pools));
        environment.put("QUARKUS_MANAGEMENT_PORT", Integer.toString(BuiltService.freePort()));
        return environment;
    }

    /** Without a storage no instance is ready. */
    private static Map<String, String> with(
            TestObjectStore storage, Map<String, String> environment) throws IOException {
        environment.putAll(storage.environment());
        return environment;
    }

    private static String health(Map<String, String> environment, String name) {
        return "https://localhost:"
                + environment.get("QUARKUS_MANAGEMENT_PORT")
                + "/q/health/"
                + name;
    }
}
