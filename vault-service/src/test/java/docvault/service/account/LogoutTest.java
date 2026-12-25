package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** The end of a login whose ID token is too old. LoginTest of stack-tests has the usual logout. */
@Covers("FR-01")
class LogoutTest {

    @Test
    void anExpiredLoginStillNamesItsPersonAndItsSession() {
        String claims =
                """
                {"iss": "TEST-issuer", "sub": "TEST-person", "sid": "TEST-session", "exp": 0}\
                """;
        String token =
                "TEST."
                        + Base64.getUrlEncoder()
                                .withoutPadding()
                                .encodeToString(claims.getBytes(StandardCharsets.UTF_8))
                        + ".TEST";

        LoginEnded ended = Logout.ofExpired(token);

        assertEquals("TEST-person", ended.sub());
        assertEquals("TEST-session", ended.sid());
        assertEquals("LoginEnded", ended.toString());
    }
}
