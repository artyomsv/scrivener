package docvault.service.vault;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import java.util.UUID;

/** Made-up unlock methods for the vault of the user of a transaction. They open nothing. */
public final class TestMethods {

    private static final UnlockMethodDao DAO = new UnlockMethodDao();

    private TestMethods() {}

    static MethodId add(Tx tx, MethodKind kind, MethodState state) {
        VaultRef vault = new VaultDao().mine(tx).orElseThrow();
        MethodId id = new MethodId(UUID.randomUUID());
        DAO.add(tx, vault, id, kind);
        boolean done =
                switch (state) {
                    case UNTESTED -> true;
                    case ENROLLED -> enrol(tx, vault, id);
                    case ACTIVE -> enrol(tx, vault, id) && DAO.activate(tx, vault, id);
                };
        if (!done) {
            throw new IllegalStateException("The method did not become " + state);
        }
        return id;
    }

    private static boolean enrol(Tx tx, VaultRef vault, MethodId id) {
        return DAO.enrol(tx, vault, id, new byte[32], new byte[32]);
    }

    /** A vault has one active code, so the old one goes first. */
    public static MethodId replaceTheCode(Tx tx) {
        tx.update("DELETE FROM vault.unlock_method WHERE kind = 'VAULT_CODE'", Binder.NONE);
        return add(tx, MethodKind.VAULT_CODE, MethodState.ACTIVE);
    }

    /** A vault in SETUP with a recovery key that nobody has enrolled yet. */
    public static MethodId startTheSetUp(Tx tx) {
        tx.update("UPDATE vault.vault SET state = 'SETUP'", Binder.NONE);
        tx.update("DELETE FROM vault.unlock_method WHERE kind = 'RECOVERY_KEY'", Binder.NONE);
        return add(tx, MethodKind.RECOVERY_KEY, MethodState.UNTESTED);
    }
}
