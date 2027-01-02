package docvault.service.deletion;

import docvault.service.account.DeletedUsers;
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
import docvault.service.web.SteadyClock;
import docvault.service.web.dao.IdempotencyDao;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Rounds of DeletionRun for the tasks of one user. Other tests share the database. */
@Singleton
public class AccountRound {

    @Inject Sql sql;
    @Inject VaultLock lock;
    @Inject Storage storage;
    @Inject ChangeSink feeds;

    /** As in the service, so they ask Keycloak. */
    @Inject StepsOfTarget allSteps;

    @Inject DeletionSteps ofRecords;
    @Inject FreeVault vault;
    @Inject VaultClosing closing;
    @Inject AccountData data;
    @Inject AccountStepDao dao;
    @Inject DeletedUsers users;
    @Inject SteadyClock clock;

    private StepsOfTarget steps;
    private StepsOfTarget withoutKeycloak;
    private Runnable atKeycloak = () -> {};

    @PostConstruct
    void connect() {
        steps = with(TestAccountEnd.none());
        withoutKeycloak =
                with(
                        new AccountEnd(
                                sql,
                                dao,
                                _ -> atKeycloak.run(),
                                users,
                                storage::deleteList,
                                feeds,
                                clock));
    }

    private StepsOfTarget with(AccountEnd end) {
        return new StepsOfTarget(
                ofRecords, new AccountSteps(sql, vault, closing, lock, dao, storage, data, end));
    }

    /** Only to the step ROWS. The made-up users have no login at a real Keycloak. */
    public void run(String sub) {
        run(sql, sub, steps);
    }

    /** All steps, with the real Keycloak. */
    public void runToTheEnd(String sub) {
        run(sql, sub, allSteps);
    }

    /** All steps. This runs in the place of the call to Keycloak. */
    public void runToTheEnd(String sub, Runnable keycloak) {
        atKeycloak = keycloak;
        run(sql, sub, withoutKeycloak);
    }

    /** With another way to end the vault, for example one that stops. */
    public void run(String sub, VaultClosing closing) {
        runIn(sql, sub, closing, feeds);
    }

    /** In another database, for example a restored one. The delete list is the same. */
    public void runIn(Sql database, String sub, VaultClosing closing) {
        runIn(database, sub, closing, ChangeSink.NONE);
    }

    /**
     * Each call is one round of all steps in a restored database, always in the same process. This
     * runs in the place of the call to Keycloak. The delete list is the same.
     */
    public Runnable roundsIn(Sql database, String sub, Runnable keycloak) {
        AccountEnd end =
                new AccountEnd(
                        database,
                        dao,
                        _ -> keycloak.run(),
                        users,
                        storage::deleteList,
                        ChangeSink.NONE,
                        clock);
        AccountSteps all = stepsIn(database, closing, ChangeSink.NONE, end);
        return () -> run(database, sub, all);
    }

    private void runIn(Sql database, String sub, VaultClosing closing, ChangeSink feeds) {
        run(database, sub, stepsIn(database, closing, feeds, TestAccountEnd.none()));
    }

    private AccountSteps stepsIn(
            Sql database, VaultClosing closing, ChangeSink feeds, AccountEnd end) {
        Vaults vaults = new Vaults(new VaultDao());
        FreeVault vault = new FreeVault(database, vaults, closing, new DeletionTaskDao());
        AccountStepDao dao = new AccountStepDao();
        AccountData data =
                new AccountData(
                        database,
                        vault,
                        vaults,
                        closing,
                        new FileDeletion(new FileDeletionDao()),
                        dao,
                        storage::files,
                        new IdempotencyDao()::deleteMine,
                        feeds,
                        Duration.ofHours(1));
        return new AccountSteps(database, vault, closing, lock, dao, storage, data, end);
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
        List<DeletionTask> tasks = due(sql, sub);
        return () -> new DeletionRun(_ -> tasks, steps, () -> true).round();
    }

    /** As two threads that have read the tasks at the same time. */
    public void runTwice(String sub) {
        List<DeletionTask> tasks = due(sql, sub);
        tasks.forEach(steps::run);
        tasks.forEach(steps::run);
    }

    private static void run(Sql database, String sub, DeletionRun.Steps steps) {
        new DeletionRun(_ -> due(database, sub), steps, () -> true).round();
    }

    /** As a worker reads them, but only those of this user. */
    static List<DeletionTask> due(Sql database, String sub) {
        return database.asWorker(tx -> new DeletionPickDao().due(tx, new UUID(0, 0), 1000)).stream()
                .filter(row -> row.sub().equals(sub))
                .map(DeletionTask::new)
                .toList();
    }
}
