package docvault.service.session;

import java.util.UUID;

/** The public ID of a vault session, for the list of sessions. It is not the lookup ID. */
public record VaultSessionId(UUID value) {}
