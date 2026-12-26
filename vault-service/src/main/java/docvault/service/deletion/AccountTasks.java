package docvault.service.deletion;

import docvault.service.db.Tx;
import docvault.service.deletion.dao.AccountTaskDao;
import docvault.service.vault.VaultId;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * The task that deletes the account of the user of the transaction (docs/spec/02, section 14.2). A
 * user has one open task at most. The caller has locked the row of the user.
 */
@Singleton
public class AccountTasks {

    private final AccountTaskDao tasks;

    /** L07. In this time the person can cancel. */
    private final Duration wait;

    @Inject
    AccountTasks(
            AccountTaskDao tasks,
            @ConfigProperty(name = "docvault.retention.deletion-wait", defaultValue = "7d")
                    Duration wait) {
        this.tasks = tasks;
        this.wait = wait;
    }

    /** The deletion starts after the waiting time, unless the person cancels it. */
    public void plan(Tx tx, UUID id, Optional<VaultId> vault) {
        tasks.plan(tx, id, vault, wait);
    }

    /** The deletion starts now, and nobody can cancel it. */
    public void start(Tx tx, UUID id, Optional<VaultId> vault) {
        tasks.start(tx, id, vault);
    }

    /** False when nothing waits, also when the deletion runs already. */
    public boolean cancel(Tx tx) {
        return tasks.cancel(tx);
    }

    /** The task that waits or runs. */
    public Optional<AccountTask> open(Tx tx) {
        return tasks.open(tx);
    }
}
