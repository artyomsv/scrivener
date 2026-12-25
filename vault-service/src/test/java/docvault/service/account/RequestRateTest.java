package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.web.TestClock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** L24 at the running service, with real logins and a clock that stands still. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-14")
class RequestRateTest {

    private static final int RATE = 20;
    private static final int PEAK = 60;

    private static final String ME = "/api/me";

    /** With a login it is 404, because no resource has it. */
    private static final String CLOSED = "/api/test-closed";

    private static final String BODIES = "/api/test/bodies";

    private static final String[] FROM_THE_APP = {
        "X-Docvault-Request", "1",
        "Origin", "https://localhost:8443",
        "Content-Type", "application/json"
    };

    @Inject TestClock clock;

    private TestUsers users;

    @BeforeEach
    void stopTheClock() {
        users = new TestUsers();
        clock.stop();
    }

    @AfterEach
    void startTheClock() {
        clock.start();
        users.close();
    }

    @Test
    void request61IsRefusedAndAnotherUserIsNotSlowed() throws Exception {
        TestBrowser a = logIn(users.add(), "TEST-sid");
        TestBrowser b = logIn(users.add(), "TEST-sid");
        send(PEAK - 1, a, CLOSED, 404);
        assertEquals("NO_VAULT", a.me().getString("appState"));

        assertRefused(a.get(CLOSED));
        assertRefused(a.get(ME));
        assertEquals("NO_VAULT", b.me().getString("appState"));
        send(PEAK - 1, b, CLOSED, 404);
        assertRefused(b.get(CLOSED));
    }

    @Test
    void aSecondLaterTheUsualNumberIsTaken() throws Exception {
        TestBrowser browser = logIn(users.add(), "TEST-sid");
        send(PEAK, browser, CLOSED, 404);
        assertRefused(browser.get(CLOSED));

        clock.move(Duration.ofSeconds(1));

        send(RATE, browser, CLOSED, 404);
        assertRefused(browser.get(CLOSED));
    }

    @Test
    void twoLoginsOfOnePersonShareTheLimit() throws Exception {
        String sub = users.add();
        TestBrowser phone = logIn(sub, "TEST-sid-1");
        TestBrowser computer = logIn(sub, "TEST-sid-2");

        send(PEAK, phone, CLOSED, 404);

        assertRefused(computer.get(CLOSED));
    }

    /** Part 03, section 2: step 3 comes first, and another site cannot use up the requests. */
    @Test
    void aRequestOfAnotherSiteIsRefusedBeforeAndDoesNotCount() throws Exception {
        TestBrowser browser = logIn(users.add(), "TEST-sid");
        for (int request = 0; request <= PEAK; request++) {
            assertEquals(403, browser.send("POST", BODIES, "{}").statusCode());
        }

        for (int request = 0; request < PEAK; request++) {
            assertEquals(204, browser.send("POST", BODIES, "{}", FROM_THE_APP).statusCode());
        }

        assertRefused(browser.send("POST", BODIES, "{}", FROM_THE_APP));
        assertEquals(403, browser.send("POST", BODIES, "{}").statusCode());
    }

    @Test
    void withoutALoginNothingCounts() throws Exception {
        TestBrowser nobody = TestBrowser.open();
        send(PEAK + 1, nobody, ME, 200);
        for (int request = 0; request <= PEAK; request++) {
            HttpResponse<String> broken = nobody.get(ME, "Cookie", "q_session=CANARY-value");
            assertEquals(200, broken.statusCode());
        }
    }

    @Test
    void thePublicConfigurationDoesNotCount() throws Exception {
        TestBrowser browser = logIn(users.add(), "TEST-sid");
        send(PEAK + 1, browser, "/api/public-config", 200);
        send(PEAK, browser, CLOSED, 404);

        assertRefused(browser.get(CLOSED));
        assertEquals(200, browser.get("/api/public-config").statusCode());
    }

    private static TestBrowser logIn(String sub, String sid) throws Exception {
        return TestBrowser.open().logIn(TestBrowser.person(sub, sid), "");
    }

    private static void send(int times, TestBrowser browser, String path, int status)
            throws Exception {
        for (int request = 0; request < times; request++) {
            assertEquals(status, browser.get(path).statusCode(), path + " " + request);
        }
    }

    private static void assertRefused(HttpResponse<String> response) {
        assertEquals(429, response.statusCode(), response::body);
        assertEquals("too_many_requests", new JsonObject(response.body()).getString("code"));
        assertEquals(List.of("1"), response.headers().allValues("Retry-After"));
        assertTrue(response.headers().firstValue("X-Request-Id").isPresent());
    }
}
