package docvault.service.session;

import docvault.service.accesslog.LockReason;
import docvault.service.vault.VaultId;

/** A session whose row is deleted now, for its line in the access log. */
public record EndedSession(VaultSessionId id, VaultId vault, LockReason reason) {}
