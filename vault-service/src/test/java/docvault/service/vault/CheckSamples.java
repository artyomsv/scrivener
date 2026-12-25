package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.vault.CheckRules.Caller;
import docvault.service.vault.CheckRules.KeyBody;
import docvault.service.vault.CheckRules.Request;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.web.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Made-up values for the tests of the check rules. */
final class CheckSamples {

    static final Instant NOW = Instant.EPOCH;
    static final CheckOwner OWNER = new CheckOwner("TEST-user", "TEST-login");
    static final KeyBody GOOD_BODY = new KeyBody("application/octet-stream", 32);

    private CheckSamples() {}

    static Caller caller(VaultAccess vault) {
        return new Caller(OWNER, vault, List.of());
    }

    /** The vault as this purpose needs it. */
    static Caller callerFor(CheckPurpose purpose) {
        return caller(purpose == CheckPurpose.UNLOCK ? VaultAccess.LOCKED : VaultAccess.OPEN);
    }

    static UnlockMethod method(MethodKind kind, MethodState state) {
        return new UnlockMethod(new MethodId(UUID.randomUUID()), kind, state, false);
    }

    /** Starts a check for this method, as the service does. */
    static UnlockCheck started(CheckPurpose purpose, UnlockMethod method) {
        Request request = new Request(purpose, method.kind(), Optional.of(method.id()));
        return permitted(CheckRules.start(callerFor(purpose), request, List.of(method), NOW));
    }

    static UnlockCheck permitted(Decision<UnlockCheck> decision) {
        return switch (decision) {
            case Permitted<UnlockCheck>(UnlockCheck check) -> check;
            case Refused<UnlockCheck>(ErrorCode code) -> throw new AssertionError(code);
        };
    }

    static void assertRefused(ErrorCode code, Decision<UnlockCheck> decision) {
        assertEquals(new Refused<UnlockCheck>(code), decision);
    }
}
