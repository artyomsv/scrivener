package docvault.service.session.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.vault.VaultId;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * The statements of SessionSweep for the rows of all users (docs/spec/02, section 14.4). They run
 * as the worker role, which cannot read the locked vault key.
 */
@Singleton
public class VaultSessionSweepDao {

    /** The idle end is never after the total end, so it alone says that a session has ended. */
    private static final String DELETE_ENDED =
            "DELETE FROM session.vault_session WHERE idle_ends_at <= now()";

    private static final String DELETE_OLD_CHECKS =
            """
            DELETE FROM session.unlock_check
             WHERE expires_at <= now() - make_interval(secs => ?)
            """;

    private static final String VAULTS_IN_USE =
            "SELECT DISTINCT vault_id FROM session.vault_session WHERE idle_ends_at > now()";

    /** Gives the number of deleted sessions. */
    public int deleteEnded(Tx tx) {
        return tx.update(DELETE_ENDED, Binder.NONE);
    }

    /**
     * Gives the number of deleted checks.
     *
     * @param kept how long a check stays after its end time. The failed ones still count for L08
     */
    public int deleteOldChecks(Tx tx, Duration kept) {
        return tx.update(
                DELETE_OLD_CHECKS, statement -> statement.setDouble(1, (double) kept.toSeconds()));
    }

    /** The vaults with a session that has not ended. No other vault may stay open in memory. */
    public List<VaultId> vaultsInUse(Tx tx) {
        return tx.list(
                VAULTS_IN_USE,
                Binder.NONE,
                row -> new VaultId(row.getObject("vault_id", UUID.class)));
    }
}
