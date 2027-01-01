package docvault.service.vault;

import docvault.service.db.Tx;
import docvault.service.vault.dao.VaultClosingDao;
import docvault.service.vault.dao.VaultRef;

/** Makes a {@link VaultClosing} for the tests of other features. */
public final class TestVaultClosing {

    private TestVaultClosing() {}

    public static VaultClosing create() {
        return new VaultClosing(new VaultClosingDao());
    }

    /** Does this in the step ROWS, before its transaction ends. */
    public static VaultClosing whenTheVaultGoes(Runnable then) {
        return new VaultClosing(new VaultClosingDao()) {
            @Override
            public void delete(Tx tx, VaultRef vault) {
                super.delete(tx, vault);
                then.run();
            }
        };
    }
}
