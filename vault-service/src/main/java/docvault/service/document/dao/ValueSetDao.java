package docvault.service.document.dao;

import docvault.service.db.Binder;
import docvault.service.db.ChangeKind;
import docvault.service.db.Tx;
import docvault.service.document.DocumentId;
import docvault.service.document.LockedValueSet;
import docvault.service.document.ValueSetId;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table vault.value_set (docs/spec/02, sections 5 and 6.11). It moves closed bytes and opens
 * nothing. Each change of a value adds a row with all values of the document. The rows before stay
 * with their data keys, so there is no update here.
 */
@Singleton
public class ValueSetDao {

    /**
     * Two writers can see the same version. The second one waits for the first at the unique key,
     * and then adds nothing. The lock on the document lets it wait for a deletion too.
     */
    private static final String ADD =
            """
            INSERT INTO vault.value_set (id, vault_id, document_id, version, locked_content)
            SELECT ?, d.vault_id, d.id, ?, ?
              FROM vault.document d
             WHERE d.vault_id = ? AND d.id = ?
               AND ? = (SELECT coalesce(max(s.version), 0) + 1 FROM vault.value_set s
                         WHERE s.vault_id = d.vault_id AND s.document_id = d.id)
               FOR KEY SHARE OF d
            ON CONFLICT ON CONSTRAINT value_set_version_uq DO NOTHING
            """;

    private static final String HAS_DOCUMENT =
            "SELECT 1 FROM vault.document WHERE vault_id = ? AND id = ?";

    private static final String ALL =
            """
            SELECT s.id, s.document_id, s.version, s.locked_content, k.locked_key, k.epoch
              FROM vault.value_set s
              LEFT JOIN vault.data_key k
                ON k.vault_id = s.vault_id AND k.record_type = 'value_set' AND k.record_id = s.id
               AND k.part = 'content' AND k.version = s.version
             WHERE s.vault_id = ? AND s.document_id = ?
             ORDER BY s.version DESC
            """;

    private static final String NEWEST = ALL + " LIMIT 1";

    /**
     * Adds the next version. Refuses with {@code not_found} when the vault has no such document,
     * and with {@code version_conflict} when the version before it is not the newest one.
     *
     * @param version one more than the one that the user saw. 1 for the first values
     */
    public void add(
            Tx tx,
            VaultRef vault,
            ValueSetId id,
            DocumentId document,
            int version,
            byte[] lockedContent) {
        int added =
                tx.update(
                        ADD,
                        statement -> {
                            statement.setObject(1, id.value());
                            statement.setInt(2, version);
                            statement.setBytes(3, lockedContent);
                            statement.setObject(4, vault.id().value());
                            statement.setObject(5, document.value());
                            statement.setInt(6, version);
                        });
        if (added == 0) {
            boolean isThere =
                    tx.one(HAS_DOCUMENT, of(vault, document), row -> row.getInt(1)).isPresent();
            throw new Refusal(isThere ? ErrorCode.VERSION_CONFLICT : ErrorCode.NOT_FOUND);
        }
        tx.update(
                "DELETE FROM vault.data_key WHERE record_type = 'value_set' AND version < ?",
                statement -> statement.setInt(1, version));
        // No answer names the ID of a value set. The browser knows it by its document.
        tx.changed(ChangeKind.VALUE_SET, document.value(), version);
    }

    /** Empty when the document has no values yet. */
    public Optional<LockedValueSet> newest(Tx tx, VaultRef vault, DocumentId document) {
        return tx.one(NEWEST, of(vault, document), ValueSetDao::read);
    }

    /** All versions of the values of this document, the newest first. */
    public List<LockedValueSet> all(Tx tx, VaultRef vault, DocumentId document) {
        return tx.list(ALL, of(vault, document), ValueSetDao::read);
    }

    private static Binder of(VaultRef vault, DocumentId document) {
        return statement -> {
            statement.setObject(1, vault.id().value());
            statement.setObject(2, document.value());
        };
    }

    /** Nobody can open the values without their key again, so this is a fault. */
    private static LockedValueSet read(ResultSet row) throws SQLException {
        byte[] lockedKey = row.getBytes("locked_key");
        if (lockedKey == null) {
            throw new IllegalStateException("a value set has no data key");
        }
        return new LockedValueSet(
                new DocumentId(row.getObject("document_id", UUID.class)),
                new LockedRecord(
                        row.getObject("id", UUID.class),
                        row.getInt("version"),
                        row.getBytes("locked_content"),
                        lockedKey,
                        row.getInt("epoch")));
    }
}
