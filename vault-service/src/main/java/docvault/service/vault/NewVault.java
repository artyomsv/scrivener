package docvault.service.vault;

/**
 * The body of POST /api/vault (docs/spec/03, section 9).
 *
 * @param restart only "true" is permitted. It replaces an own vault in SETUP, for a person who lost
 *     the vault code
 */
public record NewVault(Boolean restart) {}
