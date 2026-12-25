package docvault.service.session;

import docvault.service.vault.VaultId;

/** A session that has not ended, as the check before each use of the key sees it. */
public record StoredSession(VaultSessionId id, VaultId vault, int epoch, SessionEnds ends) {}
