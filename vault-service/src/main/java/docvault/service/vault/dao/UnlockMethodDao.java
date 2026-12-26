package docvault.service.vault.dao;

import docvault.crypto.ContentPart;
import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.LockedLabel;
import docvault.service.vault.MethodId;
import docvault.service.vault.MethodKind;
import docvault.service.vault.MethodState;
import docvault.service.vault.SealedVaultKey;
import docvault.service.vault.StoredMethod;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.unlock_method (docs/spec/02, section 5). It moves closed bytes and opens nothing.
 * Each change of a state names the state before it. So the answer "false" means that the vault has
 * no such method, or that the method is not in this state.
 */
@Singleton
public class UnlockMethodDao {

    private static final String ALL =
            """
            SELECT id, kind, state, public_key, sealed_vault_key, epoch, locked_content, created_at,
                   last_used_at
              FROM vault.unlock_method WHERE vault_id = ? ORDER BY created_at, id
            """;

    private static final String LABELS =
            """
            SELECT m.id AS method_id, m.locked_content, k.id, k.version, k.epoch, k.locked_key
              FROM vault.unlock_method m
              LEFT JOIN vault.data_key k
                ON k.vault_id = m.vault_id AND k.record_type = 'unlock_method'
               AND k.record_id = m.id AND k.part = 'content'
             WHERE m.vault_id = ? AND m.locked_content IS NOT NULL
            """;

    private static final String ADD =
            "INSERT INTO vault.unlock_method (id, vault_id, kind) VALUES (?, ?, ?)";

    private static final String ENROL =
            """
            UPDATE vault.unlock_method
               SET state = 'ENROLLED', public_key = ?, sealed_vault_key = ?, epoch = ?
             WHERE vault_id = ? AND id = ? AND state = 'UNTESTED'
            """;

    private static final String ACTIVATE =
            """
            UPDATE vault.unlock_method SET state = 'ACTIVE', tested_at = now()
             WHERE vault_id = ? AND id = ? AND state = 'ENROLLED'
            """;

    private static final String SEAL_AGAIN =
            """
            UPDATE vault.unlock_method SET sealed_vault_key = ?, epoch = ?
             WHERE vault_id = ? AND id = ? AND state <> 'UNTESTED'
            """;

    private static final String SAVE_CONTENT =
            "UPDATE vault.unlock_method SET locked_content = ? WHERE vault_id = ? AND id = ?";

    private static final String USED =
            """
            UPDATE vault.unlock_method SET last_used_at = now()
             WHERE vault_id = ? AND id = ? AND state = 'ACTIVE'
            """;

    private static final String DELETE =
            "DELETE FROM vault.unlock_method WHERE vault_id = ? AND id = ?";

    /** The methods of the vault, the oldest first. */
    public List<StoredMethod> all(Tx tx, VaultRef vault) {
        return tx.list(
                ALL,
                statement -> statement.setObject(1, vault.id().value()),
                UnlockMethodDao::read);
    }

    /** The locked labels of the methods that have one. */
    public List<LockedLabel> labels(Tx tx, VaultRef vault) {
        return tx.list(
                LABELS,
                statement -> statement.setObject(1, vault.id().value()),
                UnlockMethodDao::readLabel);
    }

    /** Adds an UNTESTED method. It has no key yet and opens nothing. */
    public void add(Tx tx, VaultRef vault, MethodId id, MethodKind kind) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setObject(2, vault.id().value());
                    statement.setString(3, kind.name());
                });
        tx.changed(ChangeKind.UNLOCK_METHOD, id.value());
    }

    /** UNTESTED to ENROLLED, with the vault key of the epoch of the vault. */
    public boolean enrol(
            Tx tx, VaultRef vault, MethodId id, byte[] publicKey, byte[] sealedVaultKey) {
        return changesOne(
                tx,
                id,
                ENROL,
                statement -> {
                    statement.setBytes(1, publicKey);
                    statement.setBytes(2, sealedVaultKey);
                    statement.setInt(3, vault.epoch());
                    statement.setObject(4, vault.id().value());
                    statement.setObject(5, id.value());
                });
    }

    /** ENROLLED to ACTIVE. The old method of this kind must be gone before. */
    public boolean activate(Tx tx, VaultRef vault, MethodId id) {
        return changesOne(tx, id, ACTIVATE, method(vault, id));
    }

    /** Gives a method that stays the vault key of the new epoch, during a key change. */
    public boolean sealAgain(Tx tx, VaultRef vault, MethodId id, byte[] sealedVaultKey) {
        return changesOne(
                tx,
                id,
                SEAL_AGAIN,
                statement -> {
                    statement.setBytes(1, sealedVaultKey);
                    statement.setInt(2, vault.epoch());
                    statement.setObject(3, vault.id().value());
                    statement.setObject(4, id.value());
                });
    }

    /** The label. Its data key goes to {@link DataKeyDao} in the same transaction. */
    public boolean saveContent(Tx tx, VaultRef vault, MethodId id, byte[] lockedContent) {
        return tx.update(
                        SAVE_CONTENT,
                        statement -> {
                            statement.setBytes(1, lockedContent);
                            statement.setObject(2, vault.id().value());
                            statement.setObject(3, id.value());
                        })
                == 1;
    }

    /** Writes the time of an unlock. Only an ACTIVE method can unlock. */
    public boolean used(Tx tx, VaultRef vault, MethodId id) {
        return changesOne(tx, id, USED, method(vault, id));
    }

    /** Without the data key of its label, which {@link DataKeyDao} deletes. */
    public boolean delete(Tx tx, VaultRef vault, MethodId id) {
        return changesOne(tx, id, DELETE, method(vault, id));
    }

    private static boolean changesOne(Tx tx, MethodId id, String sql, Binder binder) {
        boolean isChanged = tx.update(sql, binder) == 1;
        if (isChanged) {
            tx.changed(ChangeKind.UNLOCK_METHOD, id.value());
        }
        return isChanged;
    }

    private static Binder method(VaultRef vault, MethodId id) {
        return statement -> {
            statement.setObject(1, vault.id().value());
            statement.setObject(2, id.value());
        };
    }

    private static LockedLabel readLabel(ResultSet row) throws SQLException {
        byte[] lockedKey = row.getBytes("locked_key");
        MethodId method = new MethodId(row.getObject("method_id", UUID.class));
        if (lockedKey == null) {
            return new LockedLabel(method, row.getBytes("locked_content"), Optional.empty());
        }
        DataKeyName name =
                new DataKeyName(
                        "unlock_method",
                        method.value(),
                        ContentPart.CONTENT,
                        row.getInt("version"));
        return new LockedLabel(
                method,
                row.getBytes("locked_content"),
                Optional.of(
                        new LockedDataKey(
                                row.getObject("id", UUID.class),
                                name,
                                row.getInt("epoch"),
                                lockedKey)));
    }

    private static StoredMethod read(ResultSet row) throws SQLException {
        return new StoredMethod(
                new MethodId(row.getObject("id", UUID.class)),
                MethodKind.valueOf(row.getString("kind")),
                MethodState.valueOf(row.getString("state")),
                sealedVaultKey(row),
                Optional.ofNullable(row.getBytes("locked_content")),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                lastUsedAt(row));
    }

    /** The three columns are written together, so one of them speaks for all. */
    private static Optional<SealedVaultKey> sealedVaultKey(ResultSet row) throws SQLException {
        byte[] publicKey = row.getBytes("public_key");
        if (publicKey == null) {
            return Optional.empty();
        }
        return Optional.of(
                new SealedVaultKey(
                        publicKey, row.getBytes("sealed_vault_key"), row.getInt("epoch")));
    }

    private static Optional<Instant> lastUsedAt(ResultSet row) throws SQLException {
        return Optional.ofNullable(row.getObject("last_used_at", OffsetDateTime.class))
                .map(OffsetDateTime::toInstant);
    }
}
