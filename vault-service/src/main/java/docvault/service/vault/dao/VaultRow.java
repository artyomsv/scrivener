package docvault.service.vault.dao;

import docvault.service.vault.VaultState;

/**
 * What a closed vault can show of itself.
 *
 * @param ref the proof for the DAOs of its rows
 * @param version goes up with each change of the name and the persons
 */
public record VaultRow(VaultRef ref, VaultState state, int version) {}
