package docvault.service.vault.dao;

import docvault.service.db.Binder;
import docvault.service.db.Tx;
import jakarta.inject.Singleton;
import java.util.List;

/** The statements that take the keys of a whole vault away (docs/spec/02, section 14.2). */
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
            """;

    /** A check could else permit something after a restart. */
    private static final String DELETE_CHECKS =
            "DELETE FROM session.unlock_check WHERE vault_id = ?";

    /** Each place that holds a locked vault key or a locked data key. */
    private static final List<String> DELETE_KEYS =
            List.of(
                    "DELETE FROM vault.data_key WHERE vault_id = ?",
                    "DELETE FROM vault.old_vault_key WHERE vault_id = ?",
                    "DELETE FROM vault.unlock_method WHERE vault_id = ?");

    /** Locks the row of the own vault. False when it is not free, or when there is none. */
    public boolean holdFree(Tx tx) {
        return tx.one(HOLD_FREE, Binder.NONE, row -> row.getInt(1)).isPresent();
    }

    /** The caller holds the vault. */
    public void close(Tx tx, VaultRef vault) {
        change(tx, CLOSE, vault);
        change(tx, DELETE_CHECKS, vault);
    }

    /** After the commit, nobody can open the vault. The caller holds it. */
    public void deleteKeys(Tx tx, VaultRef vault) {
        DELETE_KEYS.forEach(sql -> change(tx, sql, vault));
    }

    private static void change(Tx tx, String sql, VaultRef vault) {
        tx.update(sql, statement -> statement.setObject(1, vault.id().value()));
    }
}
