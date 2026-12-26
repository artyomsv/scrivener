package docvault.service.vault;

import docvault.crypto.KeyBytes;
import docvault.service.db.Tx;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;

/**
 * Tests a vault key that did not come from an unlock method (docs/spec/01, sections 6.2 and 11.3).
 */
@Singleton
public class VaultProofs {

    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final DataKeyDao dataKeys;

    @Inject
    VaultProofs(VaultDao vaults, UnlockMethodDao methods, DataKeyDao dataKeys) {
        this.vaults = vaults;
        this.methods = methods;
        this.dataKeys = dataKeys;
    }

    /**
     * The vault of the user of this transaction. Until its end nobody else changes the methods or
     * the key. Else a change between two reads would look like damage.
     */
    public Optional<VaultRef> lockMine(Tx tx) {
        return vaults.lockMyRow(tx).map(VaultRow::ref);
    }

    /**
     * Both tests of section 6.2: the service wrote the list of the methods with this key, and the
     * key opens the content of the vault row. The caller has locked the vault.
     */
    public boolean isRight(Tx tx, KeyBytes vaultKey) {
        VaultRow vault = vaults.myRow(tx).orElseThrow();
        return VaultKeyTests.pass(
                vaultKey,
                vault,
                methods.all(tx, vault.ref()),
                vaults.proof(tx, vault.ref()),
                dataKeys.one(tx, vault.ref(), VaultKeyTests.contentOf(vault)));
    }
}
