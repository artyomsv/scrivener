package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.log.SeenLines;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestTokenKey;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The log says why a login ended without a login (docs/spec/09, section 16.2). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-11"})
class LoginRefusedTest {

    private static final String CALLBACK = "/api/auth/callback";
    private static final String GOOD = "https://localhost:8443" + CALLBACK;
    private static final String START = "/";
    private static final Pattern STATE = Pattern.compile("[?&]state=([^&]+)");
    private static final Pattern NONCE = Pattern.compile("[?&]nonce=([^&]+)");

    @Inject LoginService service;

    private final TestBrowser browser = TestBrowser.open();

    private String state;
    private String nonce;
    private String cookie;

    @BeforeEach
    void startALogin() throws Exception {
        HttpResponse<String> login = browser.get("/api/auth/login");
        state = wordOf(target(login), STATE);
        nonce = wordOf(target(login), NONCE);
        cookie =
                login.headers().allValues("Set-Cookie").stream()
                        .filter(line -> line.startsWith("q_auth"))
                        .findFirst()
                        .orElseThrow()
                        .split(";", 2)[0];
    }

    /** Else a red test leaves the fault to the next one for some seconds. */
    @AfterEach
    void forgetTheFault() {
        service.hasAnswered();
    }

    @Test
    void aGoodLoginHasNoLine() throws Exception {
        assertEquals(List.of(), codesAfter(good(), cookie, GOOD));
    }

    /** The person sees the welcome page with the reason, and not the start page without one. */
    @Test
    void theConnectionEndsBeforeTheAnswer() throws Exception {
        TestBrowser another =
                TestBrowser.open().logIn(TestBrowser.person("TEST-another", "TEST-sid-2"), "");
        String query = "?code=" + TestTokenKey.lostCode() + "&state=" + state;

        assertEquals(List.of("no_answer"), codesAfter(query, cookie, "/welcome"));

        HttpResponse<String> me = browser.get("/api/me", "X-Requested-With", "JavaScript");
        assertEquals(503, me.statusCode());
        assertEquals("login_service_unavailable", new JsonObject(me.body()).getString("code"));
        assertEquals(200, another.get("/api/me").statusCode(), "who has a login notices nothing");
        service.hasAnswered();
        assertEquals(List.of(), codesAfter(good(), cookie, GOOD));
    }

    @Test
    void keycloakDoesNotTakeTheCode() throws Exception {
        assertEquals(
                List.of("code_refused"),
                codesAfter("?code=CANARY-code&state=" + state, cookie, START));
    }

    @Test
    void theTokenIsOfAnotherLogin() throws Exception {
        assertEquals(
                List.of("token_refused"),
                codesAfter("?code=" + code("CANARY-nonce") + "&state=" + state, cookie, START));
    }

    @Test
    void keycloakSendsTheBrowserBackWithAnError() throws Exception {
        assertEquals(
                List.of("callback_refused"),
                codesAfter("?error=access_denied&state=" + state, cookie, START));
    }

    /** The login took longer than its cookie lives, or somebody opens an old address. */
    @Test
    void theCookieOfTheStartedLoginIsGone() throws Exception {
        assertEquals(List.of("state_gone"), codesAfter(good(), "TEST-other=1", START));
        assertEquals(List.of(), codesAfter("", "TEST-other=1", START));
    }

    /** For example a foreign link. It must not log this browser in as another person. */
    @Test
    void theStateIsOfAnotherBrowser() throws Exception {
        String own = cookie;
        startALogin();

        assertEquals(List.of("state_gone"), codesAfter(good(), own, START));
    }

    @Test
    void theAddressHasTwoStates() throws Exception {
        assertEquals(
                List.of("callback_refused"),
                codesAfter(good() + "&state=TEST-other", cookie, START));
    }

    @Test
    void theCookieDoesNotFitItsName() throws Exception {
        String other = cookie.split("=", 2)[0] + "=TEST-other";

        assertEquals(List.of("callback_refused"), codesAfter(good(), other, START));
    }

    @Test
    void theCookieOfTheStartedLoginIsBroken() throws Exception {
        String broken = cookie.split("=", 2)[0] + "=" + state + "|CANARY-value";

        assertEquals(
                List.of("other"), codesAfter("?code=CANARY-code&state=" + state, broken, START));
    }

    private String good() {
        return "?code=" + code(nonce) + "&state=" + state;
    }

    private static String code(String nonce) {
        String person = TestBrowser.person("TEST-user", "TEST-sid");
        return TestTokenKey.code(person + ", \"nonce\": \"" + nonce + "\"", person);
    }

    /** The service writes the line before its answer. */
    private List<String> codesAfter(String query, String cookies, String place) throws Exception {
        HttpResponse<String> back;
        SeenLines log = SeenLines.start();
        try {
            back = browser.get(CALLBACK + query, "Cookie", cookies);
        } finally {
            log.end();
        }
        assertEquals("302 " + place, back.statusCode() + " " + target(back));
        assertEquals(0, log.linesWith("CANARY-"), "the line holds no value of the request");
        return log.codesOf("login_refused");
    }

    private static String target(HttpResponse<String> answer) {
        return answer.headers().firstValue("Location").orElse("");
    }

    private static String wordOf(String target, Pattern word) {
        Matcher found = word.matcher(target);
        assertTrue(found.find());
        return found.group(1);
    }
}
