package docvault.service.deletion;

import docvault.service.db.ChangeSink;
import docvault.service.db.Sql;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.deletion.dao.DeletionPickDao;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.deletion.dao.TaskRow;
import docvault.service.session.VaultLock;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.Storage;
import docvault.service.storage.dao.FileDeletionDao;
import docvault.service.vault.VaultClosing;
import docvault.service.vault.VaultId;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultDao;
import docvault.service.web.dao.IdempotencyDao;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Rounds of DeletionRun for the tasks of one user. Other tests share the database. */
@Singleton
public class AccountRound {

    private final Sql sql;
    private final StepsOfTarget steps;
    private final VaultLock lock;
    private final Storage storage;
    private final ChangeSink feeds;

    @Inject
    AccountRound(Sql sql, StepsOfTarget steps, VaultLock lock, Storage storage, ChangeSink feeds) {
        this.sql = sql;
        this.steps = steps;
        this.lock = lock;
        this.storage = storage;
        this.feeds = feeds;
    }

    public void run(String sub) {
        run(sub, steps);
    }

    /** With another way to end the vault, for example one that stops. */
    public void run(String sub, VaultClosing closing) {
        Vaults vaults = new Vaults(new VaultDao());
        FreeVault vault = new FreeVault(sql, vaults, closing, new DeletionTaskDao());
        AccountStepDao dao = new AccountStepDao();
        AccountData data =
                new AccountData(
                        sql,
                        vault,
                        vaults,
                        closing,
                        new FileDeletion(new FileDeletionDao()),
                        dao,
                        storage::files,
                        new IdempotencyDao()::deleteMine,
                        feeds,
                        Duration.ofHours(1));
        run(sub, new AccountSteps(sql, vault, closing, lock, dao, storage, data));
    }

    /** In another database, for example a restored one. The delete list is the same. */
    public void runIn(Sql database, String sub, VaultClosing closing) {
        new AccountRound(database, steps, lock, storage, ChangeSink.NONE).run(sub, closing);
    }

    /** With a task of this user that names any vault. No way to such a row is known. */
    public void runNaming(String sub, VaultId vault) {
        steps.run(
                new DeletionTask(
                        new TaskRow(
                                UUID.randomUUID(),
                                sub,
                                Optional.of(vault),
                                DeletionTarget.ACCOUNT,
                                null,
                                DeletionStep.NEW)));
    }

    /** A round that has read its tasks already. It works on them when the caller runs it. */
    public Runnable afterItsRead(String sub) {
        List<DeletionTask> tasks = due(sub);
        return () -> new DeletionRun(_ -> tasks, steps, () -> true).round();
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
