package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.db.Tx;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.vault.VaultClosing;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.Optional;
import java.util.function.BiPredicate;

/** Holds the vault of a deleted account for one step (docs/spec/02, rule R4 and section 14.2). */
@Singleton
class FreeVault {

    private final Sql sql;
    private final Vaults vaults;
    private final VaultClosing closing;
    private final DeletionTaskDao tasks;

    @Inject
    FreeVault(Sql sql, Vaults vaults, VaultClosing closing, DeletionTaskDao tasks) {
        this.sql = sql;
        this.vaults = vaults;
        this.closing = closing;
        this.tasks = tasks;
    }

    /**
     * Holds the vault before the row of the task, as the request and the cancel do. Does nothing
     * when other work has the vault now: then the task waits for the next round. Also when the
     * person cancelled the deletion after the round read the task.
     *
     * @param step gets the vault, or nothing when the user has none any more. It says whether it
     *     did its work
     * @return what the step said, after the commit. False when the step did not run
     * @throws VaultBusyException when this went on until the deletion was late. So the log says it
     */
    boolean hold(DeletionTask task, BiPredicate<Tx, Optional<VaultRef>> step) {
        return sql.asKnownUser(
                task,
                tx -> {
                    Optional<VaultRef> mine = vaults.mine(tx);
                    // After a cancel the user can have a new vault, and this is no fault. The
                    // cancel is older than such a vault, so this question comes second.
                    if (tasks.isCancelled(tx, task.id())) {
                        return false;
                    }
                    Optional<VaultRef> vault = task.own(mine);
                    // A busy vault is not gone. Else its rows would stay, and the task would go on.
                    if (vault.isPresent() && !closing.holdFree(tx)) {
                        if (tasks.isLate(tx, task.id(), DeletionSteps.LATE)) {
                            throw new VaultBusyException();
                        }
                        return false;
                    }
                    return step.test(tx, vault);
                });
    }
}
