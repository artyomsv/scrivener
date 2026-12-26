package docvault.service.session;

import docvault.crypto.Suite1;
import docvault.service.account.Login;
import docvault.service.web.VaultCookie;
import io.vertx.ext.web.RoutingContext;
import java.util.Optional;

/**
 * What finds the session of one request.
 *
 * @param lookupId made from the session secret of the cookie
 * @param sid the login of the browser
 */
// holds content
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record SessionName(byte[] lookupId, String sid) {

    private static final Suite1 SUITE = new Suite1();

    /** The name that this browser sent. Empty without a cookie of our form. */
    static Optional<SessionName> sentBy(RoutingContext context, Login login) {
        return VaultCookie.read(context)
                .map(sessionSecret -> {
                    try (sessionSecret) {
                        return new SessionName(SUITE.sessionLookupId(sessionSecret), login.sid());
                    }
                });
    }

    @Override
    public String toString() {
        return "SessionName[" + lookupId.length + "]";
    }
}
