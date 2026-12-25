package docvault.service.vault;

import java.time.Instant;

/**
 * One row of session.unlock_check of the user and the login that asked for it.
 *
 * @param state can still be STARTED or PASSED when the time is over
 */
public record StoredCheck(
        CheckPurpose purpose, MethodId method, CheckState state, Instant expiresAt) {}
