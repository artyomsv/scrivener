package docvault.service.vault;

import docvault.service.content.ContentRefusedException;
import docvault.service.db.Tx;
import docvault.service.session.OpenVault;
import docvault.service.vault.dao.KeyChangeDao;
import docvault.service.vault.dao.UnlockMethodDao;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * What each step that writes does first: it locks the row of the vault, and it tests the key in
 * memory. With a wrong key in memory each row would look right after the writing, and the old bytes
 * would be gone.
 */
@Singleton
class KeyChangeGuard {

    private final VaultDao vaults;
    private final UnlockMethodDao methods;
    private final MethodLists lists;
    private final VaultContents contents;
    private final KeyChangeDao changes;

    @Inject
    KeyChangeGuard(
            VaultDao vaults,
            UnlockMethodDao methods,
            MethodLists lists,
            VaultContents contents,
            KeyChangeDao changes) {
        this.vaults = vaults;
        this.methods = methods;
        this.lists = lists;
        this.contents = contents;
        this.changes = changes;
    }

    /** The row of the vault comes before each other row (docs/spec/02, section 13.6). */
    RunningRelock lock(Tx tx, VaultRef vault, OpenVault open) {
        VaultRow row = lockVault(tx, vault);
        RunningRelock running = changes.running(tx, vault).orElseThrow(KeyChangeGuard::gone);
        if (!docvault.service.log.Trial.is(20)
                && lists.check(tx, row, methods.all(tx, vault), open).isEmpty()) {
            throw new KeyChangeStop(
                    docvault.service.log.Trial.is(21)
                            ? KeyChangeStop.Reason.VAULT_CONTENT_DAMAGED
                            : KeyChangeStop.Reason.METHOD_LIST_DAMAGED);
        }
        if (!isContentWhole(tx, vault, open)) {
            throw new KeyChangeStop(
                    docvault.service.log.Trial.is(21)
                            ? KeyChangeStop.Reason.METHOD_LIST_DAMAGED
                            : KeyChangeStop.Reason.VAULT_CONTENT_DAMAGED);
        }
        return running;
    }

    /** Without a test of the key, for a step that writes no data key. */
    VaultRow lockVault(Tx tx, VaultRef vault) {
        return vaults.lockMyRow(tx)
                .filter(row -> row.ref().epoch() == vault.epoch())
                .orElseThrow(KeyChangeGuard::gone);
    }

    /** A format of a newer build is no damage, but nobody can test the key with it. */
    private boolean isContentWhole(Tx tx, VaultRef vault, OpenVault open) {
        try {
            return contents.isThereAndWhole(tx, vault, open);
        } catch (Refusal | ContentRefusedException e) {
            return false;
        }
    }

    /** The state is not as this run knows it. The worker forgets all and reads it again. */
    static Refusal gone() {
        return new Refusal(ErrorCode.KEY_CHANGE_RUNNING);
    }
}
