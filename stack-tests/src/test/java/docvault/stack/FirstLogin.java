package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.stack.Browser.Page;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Map;

/** The first login of a person of create-user.sh. It sets up the second factor. */
final class FirstLogin {

    private FirstLogin() {}

    /** Gives the key of the second factor. */
    static String of(Browser browser, String name, String password)
            throws IOException, InterruptedException, GeneralSecurityException {
        assertEquals(Page.PASSWORD, browser.openApp("/api/auth/login"));
        assertEquals(
                Page.SET_UP_OF_SECOND_FACTOR,
                browser.send(Map.of("username", name, "password", password)));
        String key = browser.field("totpSecret");
        Map<String, String> setUp =
                Map.of("totpSecret", key, "totp", OneTimeCode.of(key, 0), "userLabel", "TEST");
        assertEquals(Page.START_OF_THE_APP, browser.send(setUp));
        return key;
    }
}
