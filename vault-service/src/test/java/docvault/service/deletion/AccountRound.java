package docvault.service.deletion;

import docvault.service.db.Sql;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.deletion.dao.DeletionPickDao;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.session.VaultLock;
import docvault.service.storage.Storage;
import docvault.service.vault.VaultClosing;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultDao;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.UUID;

/** Rounds of DeletionRun for the tasks of one user. Other tests share the database. */
@Singleton
public class AccountRound {

    private final Sql sql;
    private final StepsOfTarget steps;
    private final VaultLock lock;
    private final Storage storage;

    @Inject
    AccountRound(Sql sql, StepsOfTarget steps, VaultLock lock, Storage storage) {
        this.sql = sql;
        this.steps = steps;
        this.lock = lock;
        this.storage = storage;
    }

    public void run(String sub) {
        run(sub, steps);
    }

    /** With another way to end the vault, for example one that stops. */
    public void run(String sub, VaultClosing closing) {
        FreeVault vault =
                new FreeVault(sql, new Vaults(new VaultDao()), closing, new DeletionTaskDao());
        run(sub, new AccountSteps(sql, vault, closing, lock, new AccountStepDao(), storage));
    }

    /** As two threads that have read the tasks at the same time. */
    public void runTwice(String sub) {
        List<DeletionTask> tasks = due(sub);
        tasks.forEach(steps::run);
        tasks.forEach(steps::run);
    }

    private void run(String sub, DeletionRun.Steps steps) {
        new DeletionRun(_ -> due(sub), steps, () -> true).round();
    }

    private List<DeletionTask> due(String sub) {
        return sql.asWorker(tx -> new DeletionPickDao().due(tx, new UUID(0, 0), 1000)).stream()
                .filter(row -> row.sub().equals(sub))
                .map(DeletionTask::new)
                .toList();
    }
}
