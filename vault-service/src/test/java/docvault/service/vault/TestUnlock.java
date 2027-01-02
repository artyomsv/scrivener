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

    /** The same user in another browser with its own login. The methods of the vault stay. */
    public static TestBrowser openAgain(String sub) throws IOException, InterruptedException {
        TestBrowser browser = UnlockCall.logIn(sub, Instant.now()).browser();
        unlock(browser);
        return browser;
    }

    /** The new vault of a person, by the request of the page. */
    public static void makeVault(TestBrowser browser) throws IOException, InterruptedException {
        VaultCall.made(VaultCall.postBy(browser, "{}"));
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
        unlock(browser);
    }

    /** With the vault code. The browser keeps the cookie of the new session. */
    public static void unlock(TestBrowser browser) throws IOException, InterruptedException {
        UnlockCall call = new UnlockCall(browser);
        HttpResponse<String> answer = call.unlock(MethodKind.VAULT_CODE, TestKeys.CODE_KEY);
        assertEquals(200, answer.statusCode(), answer::body);
        call.keepCookie(answer);
    }

    /** The ID of a check for an action of an open vault. It has passed and is not used. */
    public static String passedCheck(TestBrowser browser, CheckPurpose purpose)
            throws IOException, InterruptedException {
        return new AccountCall(browser).passed(purpose);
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
