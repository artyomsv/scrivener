package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import io.quarkus.oidc.OIDCException;
import io.quarkus.oidc.runtime.LogoutException;
import io.quarkus.security.AuthenticationCompletionException;
import io.quarkus.security.AuthenticationFailedException;
import java.net.ConnectException;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** KeycloakLoginTest has the same with a real Keycloak that goes away. */
@Covers({"FR-01", "NFR-11"})
class LoginRenewalTest {

    @ParameterizedTest
    @MethodSource
    void onlyAMissingAnswerIsNoLogout(boolean expected, Throwable failure) {
        assertEquals(expected, LoginRenewal.gotNoAnswer(failure));
    }

    static Stream<Arguments> onlyAMissingAnswerIsNoLogout() {
        return Stream.of(
                Arguments.of(true, renewal(new ConnectException("TEST"))),
                Arguments.of(true, renewal(new NullPointerException("TEST"))),
                Arguments.of(true, renewal(new OIDCException("<html>TEST</html>"))),
                Arguments.of(true, renewal(new OIDCException("Error status:503"))),
                Arguments.of(true, renewal(new OIDCException((String) null))),
                Arguments.of(false, renewal(new OIDCException("{\"error\":\"invalid_grant\"}"))),
                Arguments.of(false, renewal(new AuthenticationFailedException("TEST"))),
                Arguments.of(false, renewal(new LogoutException())),
                Arguments.of(false, renewal(null)),
                // A broken cookie: no token was read, so nothing was renewed.
                Arguments.of(
                        false, new AuthenticationFailedException(new NullPointerException("TEST"))),
                Arguments.of(
                        false, new AuthenticationCompletionException(new ConnectException("TEST"))),
                Arguments.of(false, new IllegalStateException("TEST")));
    }

    private static Throwable renewal(Throwable cause) {
        return new AuthenticationFailedException(cause, Map.of("id_token", "TEST-token"));
    }
}
