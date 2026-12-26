package docvault.service.session;

import docvault.service.accesslog.LockReason;

/** A session whose row is deleted now, for its line in the access log. */
public record EndedSession(VaultSessionId id, LockReason reason) {}
