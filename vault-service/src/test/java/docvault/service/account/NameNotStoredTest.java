package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import docvault.arch.Covers;
import docvault.service.db.AllRows;
import docvault.service.db.PoolSettings;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpClient;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Name, email, time and end of the login are in no table and no log. The built service writes the
 * real log. The "sub" is in no log, also not when the user sends too many requests.
 */
@Covers({"NFR-17", "NFR-62"})
class NameNotStoredTest {

    private static final String NAME = "CANARY-name";
    private static final String EMAIL = "CANARY-email@example.invalid";

    /** The time of the login, 86399, and the end of the login, 10 hours later. */
    private static final Pattern LOGIN_TIMES =
            Pattern.compile("1970-01-01.23:59:59|1970-01-02.09:59:59");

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
        // The peak is then 3 requests.
        environment.put("DOCVAULT_WEB_MAX_RATE", "1");
        String address = "https://localhost:" + port;
        HttpClient client = TestCertificate.clientFor(certificate.certificate());

        try (TestUsers users = new TestUsers();
                BuiltService service = BuiltService.start(environment)) {
            String sub = users.add();
            service.waitFor(client, address + "/api/public-config", 200);
            TestBrowser browser = new TestBrowser(client, address).logIn(claims(sub), "");
            JsonObject me = browser.me();
            assertEquals(NAME, me.getString("name"));
            assertEquals(EMAIL, me.getString("email"));
            String mark = me.getString("loginMark");
            assertNotNull(mark);
            assertEquals("1970-01-02T09:59:59Z", me.getString("loginEndsAt"));
            sendUntilTheRefusal(browser);
            service.askToStop();
            service.exitCode();

            String log = service.allOutput();
            assertTrue(log.contains("\"route\":\"/api/me\""), log);
            assertTrue(log.contains("\"status\":429"), log);
            assertFalse(log.contains("CANARY-"), log);
            assertFalse(log.contains(sub), log);
            assertFalse(log.contains(mark), log);
            assertFalse(LOGIN_TIMES.matcher(log).find(), log);
            String rows = AllRows.text();
            // The search finds what is there.
            assertTrue(rows.contains(sub));
            assertFalse(rows.contains("CANARY-"));
            assertFalse(rows.contains(mark));
            assertFalse(LOGIN_TIMES.matcher(rows).find());
        }
    }

    private static void sendUntilTheRefusal(TestBrowser browser) throws Exception {
        for (int request = 0; request < 100; request++) {
            if (browser.get("/api/me").statusCode() == 429) {
                return;
            }
        }
        fail("no request was refused");
    }

    private static String claims(String sub) {
        return TestBrowser.person(sub, "CANARY-sid")
                + ", \"auth_time\": 86399"
                + ", \"name\": \"%s\", \"preferred_username\": \"%s\", \"email\": \"%s\""
                        .formatted(NAME, NAME, EMAIL);
    }
}
