package docvault.service.account;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The age of a login by a clock of the test (L06). */
@Covers("FR-16")
class FreshLoginsTest {

    private static final Instant LOGIN = Instant.EPOCH.plus(Duration.ofDays(1));
    private static final Duration MOST = Duration.ofMinutes(5);

    /** The clock of Keycloak can be ahead, so the age can be below zero. */
    @ParameterizedTest
    @CsvSource({
        "PT-1H, false",
        "PT-1M-0.001S, false",
        "PT-1M, true",
        "PT0S, true",
        "PT5M, true",
        "PT5M0.001S, false",
        "PT1H, false"
    })
    void eachLimitItselfIsFresh(Duration age, boolean isFresh) {
        assertEquals(isFresh, FreshLogins.isFresh(LOGIN, LOGIN.plus(age), MOST));
    }

    @Test
    void anOldLoginIsRefused() {
        FreshLogins rule = new FreshLogins(MOST, InstantSource.fixed(LOGIN.plus(MOST)));

        assertDoesNotThrow(() -> rule.require(at(LOGIN)));
        Refusal refusal =
                assertThrows(Refusal.class, () -> rule.require(at(LOGIN.minusSeconds(1))));
        assertEquals(ErrorCode.FRESH_LOGIN_REQUIRED, refusal.code());
    }

    /** Keycloak gives an old copy of the login the new time too. */
    @Test
    void aRenewedLoginIsNeverFresh() {
        FreshLogins rule = new FreshLogins(MOST, InstantSource.fixed(LOGIN));
        Login renewed = new Login("TEST-user", "TEST-login", LOGIN, true, "TEST", "TEST");

        assertDoesNotThrow(() -> rule.require(at(LOGIN)));
        Refusal refusal = assertThrows(Refusal.class, () -> rule.require(renewed));
        assertEquals(ErrorCode.FRESH_LOGIN_REQUIRED, refusal.code());
    }

    private static Login at(Instant time) {
        return new Login("TEST-user", "TEST-login", time, false, "TEST", "TEST");
    }
}
