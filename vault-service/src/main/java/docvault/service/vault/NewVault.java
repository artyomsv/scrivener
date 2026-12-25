package docvault.service.vault;

/**
 * The body of POST /api/vault (docs/spec/03, section 9).
 *
 * @param restart only "true" is permitted. It will replace a vault in SETUP. Until then, a user
 *     with a vault gets vault_exists also with it
 */
public record NewVault(Boolean restart) {}
