package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.oidc.OIDCException;
import io.quarkus.oidc.runtime.LogoutException;
import io.quarkus.security.AuthenticationCompletionException;
import io.quarkus.security.AuthenticationFailedException;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.HttpClosedException;
import java.net.ConnectException;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** KeycloakLoginTest has the same with a real Keycloak that goes away. */
@Covers({"FR-01", "NFR-11"})
class LoginFaultTest {

    @ParameterizedTest
    @MethodSource
    void onlyAMissingAnswerIsNoLogout(boolean expected, Throwable failure) {
        assertEquals(expected, LoginFault.gotNoAnswer(failure));
    }

    static Stream<Arguments> onlyAMissingAnswerIsNoLogout() {
        return Stream.of(
                Arguments.of(true, renewal(new ConnectException("TEST"))),
                Arguments.of(true, renewal(new NullPointerException("TEST"))),
                Arguments.of(true, renewal(new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE))),
                Arguments.of(false, renewal(new OIDCException("TEST"))),
                Arguments.of(false, renewal(new AuthenticationFailedException("TEST"))),
                Arguments.of(false, renewal(new LogoutException())),
                Arguments.of(false, renewal(null)),
                // A broken cookie: no token was read, so nothing was renewed.
                Arguments.of(
                        false, new AuthenticationFailedException(new NullPointerException("TEST"))),
                Arguments.of(true, callback(new ConnectException("TEST"))),
                Arguments.of(true, callback(new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE))),
                // A connection that ended, as Quarkus reports it. Another fault has another place.
                Arguments.of(true, callback(lostCause())),
                Arguments.of(false, callback(new NullPointerException("TEST"))),
                Arguments.of(false, callback(new OIDCException("TEST"))),
                Arguments.of(false, callback(null)),
                Arguments.of(true, new OIDCException("TEST")),
                Arguments.of(false, new IllegalStateException("TEST")));
    }

    /** Only for these does the service ask Keycloak before it says why. */
    @ParameterizedTest
    @MethodSource
    void onlyAFaultWithoutAKnownCauseIsUnclear(boolean expected, Throwable failure) {
        assertEquals(expected, LoginFault.isUnclear(failure));
    }

    static Stream<Arguments> onlyAFaultWithoutAKnownCauseIsUnclear() {
        return Stream.of(
                Arguments.of(true, callback(new NullPointerException("TEST"))),
                Arguments.of(true, callback(new IllegalStateException("TEST"))),
                Arguments.of(false, callback(new ConnectException("TEST"))),
                Arguments.of(false, callback(new OIDCException("TEST"))),
                Arguments.of(false, callback(new AuthenticationFailedException("TEST"))),
                Arguments.of(false, callback(null)),
                Arguments.of(false, renewal(new NullPointerException("TEST"))),
                Arguments.of(false, new IllegalStateException("TEST")));
    }

    /** Quarkus asks each fault of a request for tokens for its cause, also one without a cause. */
    private static Throwable lostCause() {
        return assertThrows(
                NullPointerException.class,
                () ->
                        Uni.createFrom()
                                .failure(new HttpClosedException("TEST"))
                                .onFailure()
                                .transform(Throwable::getCause)
                                .await()
                                .indefinitely());
    }

    private static Throwable callback(Throwable cause) {
        return new AuthenticationCompletionException(cause);
    }

    private static Throwable renewal(Throwable cause) {
        return new AuthenticationFailedException(cause, Map.of("id_token", "TEST-token"));
    }
}
