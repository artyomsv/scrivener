package docvault.service.vault;

import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.web.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** One check as the rules see it. A change gives a new one. */
record UnlockCheck(
        CheckOwner owner,
        CheckPurpose purpose,
        MethodId method,
        CheckState state,
        Instant expiresAt) {

    // L05
    static final Duration LIFE = Duration.ofMinutes(2);

    static UnlockCheck start(CheckOwner owner, CheckPurpose purpose, MethodId method, Instant now) {
        return new UnlockCheck(owner, purpose, method, CheckState.STARTED, now.plus(LIFE));
    }

    static UnlockCheck of(CheckOwner owner, StoredCheck row) {
        return new UnlockCheck(owner, row.purpose(), row.method(), row.state(), row.expiresAt());
    }

    boolean isTooOld(Instant now) {
        return !now.isBefore(expiresAt);
    }

    /** The check at this time. A row can still say STARTED or PASSED when its time is over. */
    UnlockCheck at(Instant now) {
        return state.canExpire() && isTooOld(now) ? with(CheckState.EXPIRED, expiresAt) : this;
    }

    /** The passed check gets a new time, so the user can finish the action. */
    Decision<UnlockCheck> after(CheckEvent event, Instant now) {
        Optional<CheckState> next = at(now).state().after(event);
        if (next.isEmpty()) {
            return new Refused<>(ErrorCode.STATE_CONFLICT);
        }
        Instant end = next.get() == CheckState.PASSED ? now.plus(LIFE) : expiresAt;
        return new Permitted<>(with(next.get(), end));
    }

    private UnlockCheck with(CheckState next, Instant end) {
        return new UnlockCheck(owner, purpose, method, next, end);
    }
}
