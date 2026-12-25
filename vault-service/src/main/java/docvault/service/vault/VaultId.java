package docvault.service.vault;

import java.util.UUID;

/** The ID of a vault (docs/spec/README, section 6). */
public record VaultId(UUID value) {}
