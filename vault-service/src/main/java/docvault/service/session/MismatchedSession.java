package docvault.service.session;

import docvault.service.vault.VaultId;

/** A session that is deleted now, because its cookie came with another login. */
public record MismatchedSession(VaultSessionId id, VaultId vault) {}
