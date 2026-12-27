package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.OwnDatabase;
import docvault.service.storage.TestObjectStore;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.sync.RequestBody;

/** The built service marks its buckets once, and the command looks at them. */
@Covers("NFR-55")
class FirstStartTest {

    private static final String KEY = "installation.json";

    private final TestCertificate certificate = new TestCertificate();

    @AfterEach
    void deleteFiles() {
        certificate.stop();
    }

    @Test
    void theServiceMarksItsBucketsAndNeverAgain() throws Exception {
        try (OwnDatabase database = new OwnDatabase();
                TestObjectStore server = TestObjectStore.start()) {
            String port = Integer.toString(BuiltService.freePort());
            Map<String, String> environment = environment(database, server);
            environment.put("QUARKUS_MANAGEMENT_PORT", port);
            String ready = "https://localhost:" + port + "/q/health/ready";
            HttpClient client = TestCertificate.clientFor(certificate.certificate());

            assertCommand(server, environment, "\"marker\":\"missing\"");
            assertEquals(List.of(), markers(server));

            try (BuiltService service = BuiltService.start(environment)) {
                service.waitFor(client, ready, 200);
                assertEquals(List.of(KEY, KEY), markers(server));
            }
            assertCommand(server, environment, "\"marker\":\"ours\"");

            server.admin().deleteObject(request -> request.bucket(TestObjectStore.VAULT).key(KEY));
            try (BuiltService service = BuiltService.start(environment)) {
                service.waitFor(client, ready, 503);
                assertTrue(
                        service.waitForOutput("\"failureCode\":\"wrong_bucket\""),
                        service.allOutput());
                assertEquals(List.of(KEY), markers(server), "only a person writes it again");
            }
            assertCommand(server, environment, "\"event\":\"storage_marked\"", "--real");
            assertEquals(List.of(KEY, KEY), markers(server));
        }
    }

    /** An empty database with a full bucket can be the wrong one, so a person must look first. */
    @Test
    void anEmptyDatabaseWithAFullBucketKeepsTheStopOfTheDeletion() throws Exception {
        try (OwnDatabase database = new OwnDatabase();
                TestObjectStore server = TestObjectStore.start()) {
            server.admin()
                    .putObject(
                            request -> request.bucket(TestObjectStore.VAULT).key("o/TEST-file"),
                            RequestBody.fromBytes(new byte[1]));
            Map<String, String> environment = environment(database, server);

            assertCommand(server, environment, "\"event\":\"storage_marked\"", "--real");

            assertRelease(environment, 0, "\"event\":\"object_garbage_released\"");
        }
    }

    @Test
    void aNewInstallationHasNoStopOfTheDeletion() throws Exception {
        try (OwnDatabase database = new OwnDatabase();
                TestObjectStore server = TestObjectStore.start()) {
            String port = Integer.toString(BuiltService.freePort());
            Map<String, String> environment = environment(database, server);
            environment.put("QUARKUS_MANAGEMENT_PORT", port);
            HttpClient client = TestCertificate.clientFor(certificate.certificate());

            try (BuiltService service = BuiltService.start(environment)) {
                service.waitFor(client, "https://localhost:" + port + "/q/health/ready", 200);
            }

            assertRelease(environment, 1, "\"failureCode\":\"not_stopped\"");
        }
    }

    private Map<String, String> environment(OwnDatabase database, TestObjectStore server)
            throws Exception {
        Map<String, String> environment =
                BuiltService.environment(certificate.start(), database.pools());
        environment.putAll(server.environment());
        return environment;
    }

    /** The command says whether something was stopped. */
    private static void assertRelease(Map<String, String> environment, int exitCode, String text)
            throws Exception {
        try (BuiltService command = BuiltService.start(environment, "release-garbage", "0")) {
            assertEquals(exitCode, command.exitCode(), command.allOutput());
            assertTrue(command.output().contains(text), command.allOutput());
        }
    }

    private static List<String> markers(TestObjectStore server) {
        return List.of(TestObjectStore.VAULT, TestObjectStore.CONTROL).stream()
                .flatMap(bucket -> server.names(bucket, KEY).stream())
                .toList();
    }

    private static void assertCommand(
            TestObjectStore server, Map<String, String> environment, String text, String... words)
            throws Exception {
        String[] command = new String[words.length + 1];
        command[0] = "mark-storage";
        System.arraycopy(words, 0, command, 1, words.length);
        try (BuiltService service = BuiltService.start(environment, command)) {
            assertEquals(0, service.exitCode(), service.allOutput());
            assertTrue(service.output().contains(text), service.allOutput());
            assertFalse(service.allOutput().contains(server.secret()), "the key is in the log");
        }
    }
}
