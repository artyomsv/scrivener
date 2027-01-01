package docvault.service.vault.dao;

import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import jakarta.inject.Singleton;

/**
 * The statements that take the keys of a vault away, and then the vault (docs/spec/02, section
 * 14.2).
 */
@Singleton
public class VaultClosingDao {

    /**
     * Stronger than the lock of other work: it is also refused while a transaction adds a row of
     * this vault, for example a data key.
     */
    private static final String HOLD_FREE =
            """
            SELECT 1 FROM vault.vault
             WHERE owner_sub = current_setting('docvault.sub') FOR UPDATE SKIP LOCKED
            """;

    /**
     * No vault key has the new epoch. Work that loaded the vault before this can hold no lock yet,
     * and it can write after the keys are gone. Then the database refuses its key as one of an old
     * epoch.
     */
    private static final String CLOSE =
            """
            UPDATE vault.vault SET state = 'CLOSING', epoch = epoch + 1, updated_at = now()
             WHERE id = ? AND owner_sub = current_setting('docvault.sub')
            RETURNING version
            """;

    /** A check could else permit something after a restart. */
    private static final String DELETE_CHECKS =
            "DELETE FROM session.unlock_check WHERE vault_id = ?";

    private static final String DELETE_DATA_KEYS = "DELETE FROM vault.data_key WHERE vault_id = ?";

    private static final String DELETE_OLD_KEYS =
            "DELETE FROM vault.old_vault_key WHERE vault_id = ?";

    /** With the sealed copies of the vault key. */
    private static final String DELETE_METHODS =
            "DELETE FROM vault.unlock_method WHERE vault_id = ?";

    /** Its keys, records and sessions go with it. A row of a file would refuse this. */
    private static final String DELETE_VAULT =
            """
            DELETE FROM vault.vault WHERE id = ? AND owner_sub = current_setting('docvault.sub')
            RETURNING version
            """;

    /** Locks the row of the own vault. False when it is not free, or when there is none. */
    public boolean holdFree(Tx tx) {
        return tx.one(HOLD_FREE, Binder.NONE, row -> row.getInt(1)).isPresent();
    }

    /** The caller holds the vault. */
    public void close(Tx tx, VaultRef vault) {
        tx.one(
                        CLOSE,
                        statement -> statement.setObject(1, vault.id().value()),
                        row -> row.getInt("version"))
                .ifPresent(now -> tx.changed(ChangeKind.VAULT, vault.id().value(), now));
        deleteRows(tx, DELETE_CHECKS, vault);
    }

    /**
     * Each place that holds a locked vault key or a locked data key. After the commit, nobody can
     * open the vault. The caller holds it.
     */
    public void deleteKeys(Tx tx, VaultRef vault) {
        deleteRows(tx, DELETE_DATA_KEYS, vault);
        deleteRows(tx, DELETE_OLD_KEYS, vault);
        deleteRows(tx, DELETE_METHODS, vault);
    }

    /** The caller holds the vault, and no file is left. */
    public void delete(Tx tx, VaultRef vault) {
        deleteRows(tx, "DELETE FROM vault.stored_object WHERE vault_id = ?", vault);
        tx.one(
                        DELETE_VAULT,
                        statement -> statement.setObject(1, vault.id().value()),
                        row -> row.getInt("version"))
                .ifPresent(last -> tx.changed(ChangeKind.VAULT, vault.id().value(), last));
    }

    private static void deleteRows(Tx tx, String sql, VaultRef vault) {
        tx.update(sql, statement -> statement.setObject(1, vault.id().value()));
    }
}
