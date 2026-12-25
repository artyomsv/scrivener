package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpClient;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Name and email of the login are in no table and no log. The built service writes the real log.
 */
@Covers({"NFR-17", "NFR-62"})
class NameNotStoredTest {

    private static final String NAME = "CANARY-name";
    private static final String EMAIL = "CANARY-email@example.invalid";

    private final TestCertificate certificate = new TestCertificate();
    private final PoolSettings pools = new PoolSettings();

    @AfterEach
    void deleteFiles() {
        certificate.stop();
        pools.stop();
    }

    @Test
    void nameAndEmailAreOnlyInTheAnswer() throws Exception {
        int port = BuiltService.freePort();
        Map<String, String> environment =
                BuiltService.environment(certificate.start(), pools.start());
        environment.put("QUARKUS_HTTP_SSL_PORT", Integer.toString(port));
        String address = "https://localhost:" + port;
        HttpClient client = TestCertificate.clientFor(certificate.certificate());

        try (TestUsers users = new TestUsers();
                BuiltService service = BuiltService.start(environment)) {
            String sub = users.add();
            service.waitFor(client, address + "/api/public-config", 200);
            JsonObject me = new TestBrowser(client, address).logIn(claims(sub), "").me();
            assertEquals(NAME, me.getString("name"));
            assertEquals(EMAIL, me.getString("email"));
            service.askToStop();
            service.exitCode();

            String log = service.allOutput();
            assertTrue(log.contains("\"route\":\"/api/me\""), log);
            assertFalse(log.contains("CANARY-"), log);
            assertFalse(log.contains(sub), log);
            String rows = AllRows.text();
            // The search finds what is there.
            assertTrue(rows.contains(sub));
            assertFalse(rows.contains("CANARY-"));
        }
    }

    private static String claims(String sub) {
        return TestBrowser.person(sub, "CANARY-sid")
                + ", \"name\": \"%s\", \"preferred_username\": \"%s\", \"email\": \"%s\""
                        .formatted(NAME, NAME, EMAIL);
    }
}
