package docvault.service.account;

import java.util.UUID;

/** The random ID of a user in the access log (docs/spec/README, section 6). */
public record LogUserId(UUID value) {}
