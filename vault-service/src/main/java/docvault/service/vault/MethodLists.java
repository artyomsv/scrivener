package docvault.service.vault;

import docvault.crypto.MethodList;
import docvault.service.db.Tx;
import docvault.service.session.MethodSealer;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** The check value of the stored list of unlock methods (docs/spec/01, section 6.2). */
@Singleton
class MethodLists {

    private final VaultDao vaults;
    private final UnlockMethodDao methods;

    @Inject
    MethodLists(VaultDao vaults, UnlockMethodDao methods) {
        this.vaults = vaults;
        this.methods = methods;
    }

    /** False when somebody else changed the list. Then no new value may be written. */
    boolean isOurs(Tx tx, VaultRow vault, MethodSealer key) {
        return vaults.proof(tx, vault.ref())
                .methodListCheck()
                .filter(check -> key.isMethodListCheck(listOf(tx, vault), check))
                .isPresent();
    }

    /** The last step of each change of the list. */
    void save(Tx tx, VaultRow vault, MethodSealer key) {
        byte[] check = key.methodListCheck(listOf(tx, vault));
        if (!vaults.saveMethodListCheck(tx, vault.ref(), check)) {
            throw new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
        }
    }

    private MethodList listOf(Tx tx, VaultRow vault) {
        return VaultKeyTests.listOf(vault, methods.all(tx, vault.ref()));
    }
}
