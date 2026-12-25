package docvault.service.session;

import docvault.service.vault.VaultId;

/**
 * This vault is in memory now, after an unlock or after a restart of the service. The end of the
 * vault waits for the observers. When one of them fails, the vault is dropped again.
 */
public record VaultOpened(VaultId vault) {}
