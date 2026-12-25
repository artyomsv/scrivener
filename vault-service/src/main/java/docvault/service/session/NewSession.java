package docvault.service.session;

import java.time.Instant;

/**
 * What a new row of session.vault_session needs beside its vault.
 *
 * @param lookupId made from the session secret. The secret itself is only in the cookie
 * @param sid the login of the browser
 * @param lockedVaultKey locked with a key that is also made from the session secret
 * @param totalEndsAt in whole milliseconds, because lockedVaultKey is bound to it
 */
// holds content
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record NewSession(
        VaultSessionId id,
        byte[] lookupId,
        String sid,
        DeviceType device,
        byte[] lockedVaultKey,
        Instant totalEndsAt) {

    @Override
    public String toString() {
        return "NewSession[" + id + "]";
    }
}
