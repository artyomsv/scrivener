package docvault.service.account;

import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Has the person typed the password a short time ago (docs/spec/01, section 12.2)? An action asks
 * this when it needs the person but no open vault.
 *
 * <p>The time alone is not enough. Keycloak keeps it for its whole session, so after a new login of
 * the person, an old copy of the login cookie gets the new time with its next token. A copy of the
 * cookie of Keycloak gets it with a new login. So the password must belong to this very token.
 */
@Singleton
public class FreshLogins {

    /** The clock of Keycloak can be a little ahead of ours. */
    private static final Duration AHEAD = Duration.ofMinutes(1);

    private final Duration most;
    private final InstantSource clock;

    @Inject
    FreshLogins(
            @ConfigProperty(name = "docvault.checks.fresh-login", defaultValue = "5m")
                    Duration most) {
        this(most, InstantSource.system());
    }

    FreshLogins(Duration most, InstantSource clock) {
        this.most = most;
        this.clock = clock;
    }

    /**
     * Refuses a login that is too old, or that needed no password. The page then asks for a fresh
     * one.
     */
    public void require(Login login) {
        if (!isFresh(login)) {
            throw new Refusal(ErrorCode.FRESH_LOGIN_REQUIRED);
        }
    }

    boolean isFresh(Login login) {
        return login.byPassword() && isFresh(login.at(), clock.instant(), most);
    }

    static boolean isFresh(Instant login, Instant now, Duration most) {
        return !login.isAfter(now.plus(AHEAD)) && !login.isBefore(now.minus(most));
    }
}
