package docvault.service.session.dao;

import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.session.MismatchedSession;
import docvault.service.vault.VaultId;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The statements for the rows of all users: SessionSweep (docs/spec/02, section 14.4), and a cookie
 * that came with the login of somebody else (docs/spec/01, section 10.4). They run as the worker
 * role, which cannot read the locked vault key.
 */
@Singleton
public class VaultSessionSweepDao {

    /** The idle end is never after the total end, so it alone says that a session has ended. */
    private static final String USERS_WITH_ENDED =
            "SELECT DISTINCT sub FROM session.vault_session WHERE idle_ends_at <= now()";

    private static final String DELETE_OLD_CHECKS =
            """
            DELETE FROM session.unlock_check
             WHERE expires_at <= now() - make_interval(secs => ?)
            """;

    private static final String VAULTS_IN_USE =
            "SELECT DISTINCT vault_id FROM session.vault_session WHERE idle_ends_at > now()";

    /** The rows of the asking user are the work of VaultSessionDao. An ended row is no alarm. */
    private static final String DELETE_OF_ANOTHER_USER =
            """
            DELETE FROM session.vault_session
             WHERE lookup_id = ? AND sub <> ? AND idle_ends_at > now()
            RETURNING id, vault_id, sub
            """;

    /**
     * Ends the session of this cookie when it is of another user.
     *
     * @param sub the user who sent the cookie
     */
    public Optional<MismatchedSession> deleteOfAnotherUser(Tx tx, byte[] lookupId, String sub) {
        return tx.one(
                DELETE_OF_ANOTHER_USER,
                statement -> {
                    statement.setBytes(1, lookupId);
                    statement.setString(2, sub);
                },
                row -> {
                    MismatchedSession ended = VaultSessionDao.readMismatched(row);
                    tx.changedOf(
                            row.getString("sub"), ChangeKind.VAULT_SESSION, ended.id().value());
                    return ended;
                });
    }

    /**
     * The "sub" of each user with a session whose time is over. Each such session gets a line in
     * the log of its user, and this role cannot write it. So VaultSessionDao deletes the rows.
     */
    public List<String> usersWithEnded(Tx tx) {
        return tx.list(USERS_WITH_ENDED, Binder.NONE, row -> row.getString("sub"));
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
