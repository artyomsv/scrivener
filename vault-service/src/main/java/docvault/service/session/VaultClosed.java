package docvault.service.session;

import docvault.service.vault.VaultId;

/**
 * The key of this vault is overwritten. The same vault can open again only after all observers have
 * ended, so this event never comes after the next {@link VaultOpened}.
 */
public record VaultClosed(VaultId vault) {}
