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
import java.net.http.HttpResponse;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The log says why a login ended without a login (docs/spec/09, section 16.2). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-01", "NFR-11"})
class LoginRefusedTest {

    private static final String CALLBACK = "/api/auth/callback";
    private static final Pattern STATE = Pattern.compile("[?&]state=([^&]+)");
    private static final Pattern NONCE = Pattern.compile("[?&]nonce=([^&]+)");

    private final TestBrowser browser = TestBrowser.open();

    private String state;
    private String nonce;
    private String cookie;

    @BeforeEach
    void startALogin() throws Exception {
        HttpResponse<String> login = browser.get("/api/auth/login");
        String target = login.headers().firstValue("Location").orElseThrow();
        state = wordOf(target, STATE);
        nonce = wordOf(target, NONCE);
        cookie =
                login.headers().allValues("Set-Cookie").stream()
                        .filter(line -> line.startsWith("q_auth"))
                        .findFirst()
                        .orElseThrow()
                        .split(";", 2)[0];
    }

    @Test
    void aGoodLoginHasNoLine() throws Exception {
        assertEquals(List.of(), codesAfter("?code=" + code(nonce) + "&state=" + state, cookie));
    }

    @Test
    void keycloakDoesNotTakeTheCode() throws Exception {
        assertEquals(
                List.of("code_refused"), codesAfter("?code=CANARY-code&state=" + state, cookie));
    }

    @Test
    void theTokenIsOfAnotherLogin() throws Exception {
        assertEquals(
                List.of("token_refused"),
                codesAfter("?code=" + code("CANARY-nonce") + "&state=" + state, cookie));
    }

    @Test
    void keycloakSendsTheBrowserBackWithAnError() throws Exception {
        assertEquals(
                List.of("callback_refused"),
                codesAfter("?error=access_denied&state=" + state, cookie));
    }

    /** The login took longer than its cookie lives, or somebody opens an old address. */
    @Test
    void theCookieOfTheStartedLoginIsGone() throws Exception {
        assertEquals(
                List.of("state_gone"),
                codesAfter("?code=" + code(nonce) + "&state=" + state, "TEST-other=1"));
        assertEquals(List.of(), codesAfter("", "TEST-other=1"));
    }

    @Test
    void theCookieOfTheStartedLoginIsBroken() throws Exception {
        String broken = cookie.split("=", 2)[0] + "=" + state + "|CANARY-value";

        assertEquals(List.of("other"), codesAfter("?code=CANARY-code&state=" + state, broken));
    }

    private static String code(String nonce) {
        String person = TestBrowser.person("TEST-user", "TEST-sid");
        return TestTokenKey.code(person + ", \"nonce\": \"" + nonce + "\"", person);
    }

    /** The service writes the line before its answer. */
    private List<String> codesAfter(String query, String cookies) throws Exception {
        SeenLines log = SeenLines.start();
        try {
            assertEquals(302, browser.get(CALLBACK + query, "Cookie", cookies).statusCode());
        } finally {
            log.end();
        }
        assertEquals(0, log.linesWith("CANARY-"), "the line holds no value of the request");
        return log.codesOf("login_refused");
    }

    private static String wordOf(String target, Pattern word) {
        Matcher found = word.matcher(target);
        assertTrue(found.find());
        return found.group(1);
    }
}
