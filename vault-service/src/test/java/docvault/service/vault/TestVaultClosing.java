package docvault.service.vault;

import docvault.service.vault.dao.VaultClosingDao;

/** Makes a {@link VaultClosing} for the tests of other features. */
public final class TestVaultClosing {

    private TestVaultClosing() {}

    public static VaultClosing create() {
        return new VaultClosing(new VaultClosingDao());
    }
}
