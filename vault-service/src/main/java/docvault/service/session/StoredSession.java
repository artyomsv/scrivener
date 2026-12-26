package docvault.service.session;

import docvault.service.vault.VaultId;

/**
 * A session that has not ended, as the check before each use of the key sees it.
 *
 * @param epoch of the vault key that the session holds
 * @param vaultEpoch of the vault, from the same read. With two reads, a key change between them
 *     would look like a session with an old key
 */
public record StoredSession(
        VaultSessionId id, VaultId vault, int epoch, int vaultEpoch, SessionEnds ends) {

    /** False after a key change that this session has missed. */
    boolean hasKeyOfItsVault() {
        return epoch == vaultEpoch;
    }
}
