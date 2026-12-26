package docvault.service.session.dao;

import docvault.service.db.Tx;
import docvault.service.session.EndedSession;
import docvault.service.vault.dao.VaultRef;
import jakarta.inject.Singleton;
import java.util.List;

/**
 * What a key change does with the rows of session.vault_session (docs/spec/01, section 16.1, step
 * 9). The {@link VaultRef} has the new epoch.
 */
@Singleton
public class SessionKeyDao {

    private static final String LOCK_AGAIN =
            """
            UPDATE session.vault_session SET locked_vault_key = ?, epoch = ?
             WHERE lookup_id = ? AND sub = current_setting('docvault.sub') AND sid = ?
               AND vault_id = ? AND now() < least(idle_ends_at, total_ends_at)
            """;

    private static final String DELETE_OTHERS =
            """
            DELETE FROM session.vault_session
             WHERE vault_id = ? AND sub = current_setting('docvault.sub') AND lookup_id <> ?
            RETURNING id, vault_id,
                      CASE WHEN total_ends_at <= now() THEN 'TOTAL'
                           WHEN idle_ends_at <= now() THEN 'IDLE'
                           ELSE 'METHOD_REMOVED' END AS reason
            """;

    /** Gives the session of this cookie the new vault key. False when it has ended. */
    public boolean lockAgain(
            Tx tx, VaultRef vault, byte[] lookupId, String sid, byte[] lockedVaultKey) {
        return tx.update(
                        LOCK_AGAIN,
                        statement -> {
                            statement.setBytes(1, lockedVaultKey);
                            statement.setInt(2, vault.epoch());
                            statement.setBytes(3, lookupId);
                            statement.setString(4, sid);
                            statement.setObject(5, vault.id().value());
                        })
                == 1;
    }

    /** Deletes all sessions of the vault. */
    public List<EndedSession> deleteAll(Tx tx, VaultRef vault) {
        // No session has an empty name, so each one is "another" one.
        return deleteOthers(tx, vault, new byte[0]);
    }

    /** Deletes the sessions of the vault in all other browsers. */
    public List<EndedSession> deleteOthers(Tx tx, VaultRef vault, byte[] lookupId) {
        return tx.list(
                DELETE_OTHERS,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setBytes(2, lookupId);
                },
                VaultSessionDao::readEnded);
    }
}
