package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.account.TestBrowser;
import docvault.service.account.TestUsers;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;

/** Opens the vault of a made-up user in a browser, for the tests of paths with the state V. */
public final class TestUnlock {

    private static final String COOKIE = "__Host-docvault";

    private TestUnlock() {}

    /** A new login of a new user with an ACTIVE vault that is open. */
    public static TestBrowser openNew(TestUsers users, String sub)
            throws IOException, InterruptedException {
        TestBrowser browser = UnlockCall.logIn(sub, Instant.now()).browser();
        users.addVault(sub, "ACTIVE");
        open(users, sub, browser);
        return browser;
    }

    /** Gives the vault new unlock methods and unlocks it with its code, as the person does. */
    public static void open(TestUsers users, String sub, TestBrowser browser)
            throws IOException, InterruptedException {
        users.asUser(
                sub,
                tx -> {
                    TestKeys.put(tx, TestKeys.VAULT_KEY);
                    return true;
                });
        UnlockCall call = new UnlockCall(browser);
        HttpResponse<String> answer = call.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY);
        assertEquals(200, answer.statusCode(), answer::body);
        call.keepCookie(answer);
    }

    /** The person locks the vault in this browser. */
    public static HttpResponse<String> lock(TestBrowser browser)
            throws IOException, InterruptedException {
        return new UnlockCall(browser).lock();
    }

    /** Sends the right vault code, also to a vault that must not open. */
    public static HttpResponse<String> tryCode(TestBrowser browser)
            throws IOException, InterruptedException {
        return new UnlockCall(browser).unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY);
    }

    /** The browser sends no vault cookie any more. The session stays in the database. */
    public static void forget(TestBrowser browser) {
        browser.keep(COOKIE, "");
    }
}
