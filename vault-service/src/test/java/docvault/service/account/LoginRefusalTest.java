package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import io.quarkus.oidc.OIDCException;
import io.quarkus.security.AuthenticationFailedException;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** LoginRefusedTest has the same with the login of Quarkus. */
@Covers({"FR-01"})
class LoginRefusalTest {

    @ParameterizedTest
    @MethodSource
    void eachCauseHasItsCode(String code, Throwable cause) {
        assertEquals(code, LoginRefusal.of(cause).toString());
    }

    static Stream<Arguments> eachCauseHasItsCode() {
        return Stream.of(
                Arguments.of("callback_refused", null),
                Arguments.of("code_refused", new OIDCException("TEST")),
                Arguments.of("token_refused", new AuthenticationFailedException("TEST")),
                Arguments.of("answer_lost", new NullPointerException("TEST")),
                Arguments.of("other", new IllegalStateException("TEST")));
    }
}
