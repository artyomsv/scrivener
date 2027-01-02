package docvault.service.deletion;

import docvault.service.accesslog.WorkingAccessLog;
import docvault.service.account.DeletedUsers;
import docvault.service.account.dao.UserDao;
import docvault.service.db.ChangeSink;
import docvault.service.db.OneConnection;
import docvault.service.db.Sql;
import docvault.service.db.Stops;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.session.VaultLock;
import docvault.service.storage.DeleteList;
import docvault.service.storage.FileDeletion;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.dao.FileDeletionDao;
import docvault.service.vault.TestVaultClosing;
import docvault.service.vault.VaultClosing;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultDao;
import docvault.service.web.TestClock;
import docvault.service.web.dao.IdempotencyDao;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.UUID;

/**
 * Starts the deletion of accounts as a new process does. All its objects are new, so nothing is
 * left of an older one, also not the time since when a login is gone. Only the open vaults are
 * those of the running service.
 */
@Singleton
public class DeletionProcesses {

    /** L18. */
    private static final Duration UNFINISHED = Duration.ofHours(1);

    @Inject VaultLock lock;
    @Inject TestLoginDeletion logins;

    /** One process. It works on the account of one user, because other tests share the database. */
    public static final class DeletionProcess {

        private final TestClock clock;
        private final Sql sql;
        private final AccountSteps steps;

        private DeletionProcess(TestClock clock, Sql sql, AccountSteps steps) {
            this.clock = clock;
            this.sql = sql;
            this.steps = steps;
        }

        /** The rounds until the account is gone. A fault goes to the test and not to the log. */
        public void runToTheEnd(String sub) {
            round(sub);
            round(sub);
            clock.skip(AccountEnd.OLD_TOKENS);
            round(sub);
        }

        private void round(String sub) {
            AccountRound.due(sql, sub).stream()
                    .filter(task -> task.target() == DeletionTarget.ACCOUNT)
                    .forEach(steps::run);
        }
    }

    /** Each call of this process to the database, S3 and Keycloak is one of these stops. */
    public DeletionProcess start(
            OneConnection connections, ObjectStore files, DeleteList list, Stops stops) {
        Sql sql = stops.sql(connections);
        TestClock clock = new TestClock();
        ObjectStore store = stops.around(ObjectStore.class, files);
        DeleteList entries = stops.around(DeleteList.class, list);
        LoginDeletion keycloak = logins.through(stops);
        VaultClosing closing = TestVaultClosing.create();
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
                        () -> store,
                        new IdempotencyDao()::deleteMine,
                        ChangeSink.NONE,
                        UNFINISHED);
        DeletedUsers users = new DeletedUsers(new UserDao(), WorkingAccessLog.make());
        AccountEnd end =
                new AccountEnd(
                        sql, dao, keycloak::delete, users, () -> entries, ChangeSink.NONE, clock);
        return new DeletionProcess(
                clock,
                sql,
                new AccountSteps(sql, vault, closing, lock, dao, () -> entries, data, end));
    }

    /** The write of this file began so long ago that no process writes it any more. */
    public static void leaveTheWrite(UUID owner) {
        TestPurge.passMinutes(owner, (int) UNFINISHED.toMinutes() * 2);
    }
}
