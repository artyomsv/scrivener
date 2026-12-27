package docvault.service.vault.dao;

import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.VaultId;
import docvault.service.vault.VaultState;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

/** The table vault.vault (docs/spec/02, section 5). */
@Singleton
public class VaultDao {

    /** The filter of the DAO. Row-level security is the second wall behind it. */
    private static final String MINE =
            """
            SELECT id, epoch FROM vault.vault
             WHERE owner_sub = current_setting('docvault.sub')
            """;

    private static final String MY_STATE =
            """
            SELECT state FROM vault.vault
             WHERE owner_sub = current_setting('docvault.sub')
            """;

    private static final String MY_ROW =
            """
            SELECT id, epoch, state, version FROM vault.vault
             WHERE owner_sub = current_setting('docvault.sub')
            """;

    private static final String PROOF =
            """
            SELECT method_list_check, locked_content FROM vault.vault
             WHERE id = ? AND owner_sub = current_setting('docvault.sub')
            """;

    private static final String SAVE_METHOD_LIST_CHECK =
            """
            UPDATE vault.vault SET method_list_check = ?
             WHERE id = ? AND epoch = ? AND owner_sub = current_setting('docvault.sub')
            """;

    private static final String SAVE_CONTENT =
            """
            UPDATE vault.vault SET locked_content = ?
             WHERE id = ? AND epoch = ? AND owner_sub = current_setting('docvault.sub')
            """;

    private static final String CONTENT =
            """
            SELECT v.id, v.version, v.locked_content, k.locked_key, k.epoch
              FROM vault.vault v
              JOIN vault.data_key k
                ON k.vault_id = v.id AND k.record_type = 'vault' AND k.record_id = v.id
               AND k.part = 'content' AND k.version = v.version
             WHERE v.id = ? AND v.locked_content IS NOT NULL
               AND v.owner_sub = current_setting('docvault.sub')
            """;

    private static final String SAVE_NEXT_CONTENT =
            """
            UPDATE vault.vault
               SET version = version + 1, locked_content = ?, updated_at = now()
             WHERE id = ? AND epoch = ? AND version = ?
               AND owner_sub = current_setting('docvault.sub')
            """;

    private static final String LAST_KEY_NUMBER =
            """
            SELECT last_key_number FROM vault.vault
             WHERE id = ? AND owner_sub = current_setting('docvault.sub')
            """;

    private static final String RAISE_KEY_NUMBER =
            """
            UPDATE vault.vault SET last_key_number = greatest(last_key_number, ?)
             WHERE id = ? AND owner_sub = current_setting('docvault.sub')
            """;

    /** The database refuses it without a check value and without content. */
    private static final String ACTIVATE =
            """
            UPDATE vault.vault SET state = 'ACTIVE'
             WHERE id = ? AND epoch = ? AND state = 'SETUP'
               AND owner_sub = current_setting('docvault.sub')
            RETURNING version
            """;

    private static final String DELETE_SET_UP =
            """
            DELETE FROM vault.vault
             WHERE id = ? AND state = 'SETUP' AND owner_sub = current_setting('docvault.sub')
            RETURNING version
            """;

    private static final String NEXT_EPOCH =
            """
            UPDATE vault.vault SET epoch = epoch + 1
             WHERE id = ? AND epoch = ? AND owner_sub = current_setting('docvault.sub')
            RETURNING id, epoch, state, version
            """;

    /** Lets others add rows of this vault, but only one transaction at a time gets past it. */
    private static final String LOCK_MY_ROW = MY_ROW + " FOR NO KEY UPDATE";

    private static final String LOCK_MY_FREE_ROW = LOCK_MY_ROW + " SKIP LOCKED";

    /**
     * Two requests can come at the same time. The second one waits for the first transaction. Then
     * it adds nothing, or it makes the vault when the first one failed. The state SETUP and the
     * epoch 1 are the defaults of the table.
     */
    private static final String CREATE =
            """
            INSERT INTO vault.vault (id, owner_sub)
            SELECT ?, sub FROM vault.app_user
             WHERE sub = current_setting('docvault.sub')
            ON CONFLICT (owner_sub) DO NOTHING
            """;

    /** Makes the vault. False when this user has one, and also when there is no user row. */
    public boolean create(Tx tx, VaultId id) {
        boolean isNew = tx.update(CREATE, statement -> statement.setObject(1, id.value())) == 1;
        if (isNew) {
            tellNewState(tx, id, 1);
        }
        return isNew;
    }

    /** The vault of the user of this transaction. Empty when this user has none. */
    public Optional<VaultRef> mine(Tx tx) {
        return tx.one(MINE, Binder.NONE, VaultDao::ref);
    }

    /** The same vault with what it can show while it is closed. */
    public Optional<VaultRow> myRow(Tx tx) {
        return tx.one(MY_ROW, Binder.NONE, VaultDao::row);
    }

    /** The same, and no other transaction locks or changes it before this one ends. */
    public Optional<VaultRow> lockMyRow(Tx tx) {
        return tx.one(LOCK_MY_ROW, Binder.NONE, VaultDao::row);
    }

    /** The same without waiting. Empty also when another transaction has the row now. */
    public Optional<VaultRow> lockMyFreeRow(Tx tx) {
        return tx.one(LOCK_MY_FREE_ROW, Binder.NONE, VaultDao::row);
    }

    /** What tests the vault key of this vault, as this transaction sees it. */
    public VaultProof proof(Tx tx, VaultRef vault) {
        return tx.one(
                        PROOF,
                        statement -> statement.setObject(1, vault.id().value()),
                        row ->
                                new VaultProof(
                                        Optional.ofNullable(row.getBytes("method_list_check")),
                                        Optional.ofNullable(row.getBytes("locked_content"))))
                .orElseThrow();
    }

    /** Belongs to each change of the unlock methods. False when the vault has another key now. */
    public boolean saveMethodListCheck(Tx tx, VaultRef vault, byte[] check) {
        return save(tx, SAVE_METHOD_LIST_CHECK, vault, check);
    }

    /**
     * The locked content with its data key. Empty before the first one, and also when the key is
     * lost. {@link #proof} tells the two apart.
     */
    public Optional<LockedRecord> content(Tx tx, VaultRef vault) {
        return tx.one(
                CONTENT,
                statement -> statement.setObject(1, vault.id().value()),
                VaultDao::readContent);
    }

    private static LockedRecord readContent(ResultSet row) throws SQLException {
        return new LockedRecord(
                row.getObject("id", UUID.class),
                row.getInt("version"),
                row.getBytes("locked_content"),
                row.getBytes("locked_key"),
                row.getInt("epoch"));
    }

    /**
     * Writes the next version. False when the vault has another version or another key now.
     *
     * @param version the one that the user saw
     */
    public boolean saveNextContent(Tx tx, VaultRef vault, int version, byte[] lockedContent) {
        int changed =
                tx.update(
                        SAVE_NEXT_CONTENT,
                        statement -> {
                            statement.setBytes(1, lockedContent);
                            statement.setObject(2, vault.id().value());
                            statement.setInt(3, vault.epoch());
                            statement.setInt(4, version);
                        });
        if (changed == 1) {
            tx.changed(ChangeKind.VAULT, vault.id().value(), version + 1);
        }
        return changed == 1;
    }

    /**
     * The first content. The version stays. Its data key goes to {@link DataKeyDao} in the same
     * transaction.
     */
    public boolean saveContent(Tx tx, VaultRef vault, byte[] lockedContent) {
        return save(tx, SAVE_CONTENT, vault, lockedContent);
    }

    private static boolean save(Tx tx, String sql, VaultRef vault, byte[] value) {
        return tx.update(
                        sql,
                        statement -> {
                            statement.setBytes(1, value);
                            statement.setObject(2, vault.id().value());
                            statement.setInt(3, vault.epoch());
                        })
                == 1;
    }

    /**
     * The first write of a key change: from now on the database refuses each row of the old epoch.
     * Empty when the vault has another epoch already.
     */
    public Optional<VaultRow> nextEpoch(Tx tx, VaultRef vault) {
        return tx.one(
                NEXT_EPOCH,
                statement -> {
                    statement.setObject(1, vault.id().value());
                    statement.setInt(2, vault.epoch());
                },
                VaultDao::row);
    }

    /**
     * With all its rows. False when it is not in SETUP. A stored object of the vault refuses it.
     */
    public boolean deleteSetUp(Tx tx, VaultRef vault) {
        Optional<Integer> version =
                tx.one(
                        DELETE_SET_UP,
                        statement -> statement.setObject(1, vault.id().value()),
                        row -> row.getInt("version"));
        version.ifPresent(last -> tellNewState(tx, vault.id(), last));
        return version.isPresent();
    }

    /**
     * The highest number of a recovery key so far, also of one that is gone. 0 before the first.
     */
    public int lastKeyNumber(Tx tx, VaultRef vault) {
        return tx.one(
                        LAST_KEY_NUMBER,
                        statement -> statement.setObject(1, vault.id().value()),
                        row -> row.getInt(1))
                .orElseThrow();
    }

    /** It never goes down. */
    public void raiseKeyNumber(Tx tx, VaultRef vault, int number) {
        tx.update(
                RAISE_KEY_NUMBER,
                statement -> {
                    statement.setInt(1, number);
                    statement.setObject(2, vault.id().value());
                });
    }

    /** SETUP to ACTIVE. */
    public boolean activate(Tx tx, VaultRef vault) {
        Optional<Integer> version =
                tx.one(
                        ACTIVATE,
                        statement -> {
                            statement.setObject(1, vault.id().value());
                            statement.setInt(2, vault.epoch());
                        },
                        row -> row.getInt("version"));
        version.ifPresent(now -> tellNewState(tx, vault.id(), now));
        return version.isPresent();
    }

    /** The state of the vault is a part of what the account shows first. */
    private static void tellNewState(Tx tx, VaultId id, int version) {
        tx.changed(ChangeKind.VAULT, id.value(), version);
        tx.changed(ChangeKind.ACCOUNT, id.value());
    }

    /** The state of the same vault. */
    public Optional<VaultState> myState(Tx tx) {
        return tx.one(MY_STATE, Binder.NONE, row -> VaultState.valueOf(row.getString("state")));
    }

    private static VaultRow row(ResultSet row) throws SQLException {
        return new VaultRow(
                ref(row), VaultState.valueOf(row.getString("state")), row.getInt("version"));
    }

    private static VaultRef ref(ResultSet row) throws SQLException {
        return new VaultRef(new VaultId(row.getObject("id", UUID.class)), row.getInt("epoch"));
    }
}
