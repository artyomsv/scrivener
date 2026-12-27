package docvault.service.document;

import docvault.service.db.Tx;
import docvault.service.document.dao.ValueSetDao;
import docvault.service.session.OpenVault;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The values of the documents (docs/spec/02, section 6.11). This is the only way to write or open
 * them, so nobody forgets the lock of the vault or the look at the document.
 */
@Singleton
public class ValueSets {

    private static final ValueSetFormat FORMAT = new ValueSetFormat();

    private final Vaults vaults;
    private final LockedRecords records;
    private final ValueSetDao values;

    @Inject
    ValueSets(Vaults vaults, LockedRecords records, ValueSetDao values) {
        this.vaults = vaults;
        this.records = records;
        this.values = values;
    }

    /**
     * Adds the next version of the values. The one before stays with its data key.
     *
     * <p>The row of the vault comes first (docs/spec/02, rule R4). The trigger of the data keys
     * wants it too, and at that time this transaction already holds the document.
     *
     * <p>So the caller holds no upload and no document yet, or it already holds the row of the
     * vault. The intake of a job locks the upload, so it must take the row of the vault before that
     * (docs/spec/05, section 6.5).
     *
     * @param version one more than the one that the user saw. 1 for the first values
     * @param content names its document
     */
    public void add(Tx tx, VaultRef ref, OpenVault vault, int version, ValueSetContentV1 content) {
        if (!vaults.holdRow(tx, ref)) {
            throw new Refusal(ErrorCode.VAULT_LOCKED);
        }
        ValueSetId id = new ValueSetId(UUID.randomUUID());
        DocumentId document = new DocumentId(content.documentId());
        records.writeBeside(
                tx,
                ref,
                vault,
                new NewVersion<>(FORMAT, id.value(), version, content),
                locked -> {
                    values.add(tx, ref, id, document, version, locked);
                    return true;
                });
    }

    /** Empty when the document has no values yet. */
    public Optional<ValueSet> newest(Tx tx, VaultRef ref, OpenVault vault, DocumentId document) {
        return values.newest(tx, ref, document).map(row -> open(vault, row));
    }

    /** All versions of the values of this document, the newest first. */
    public List<ValueSet> all(Tx tx, VaultRef ref, OpenVault vault, DocumentId document) {
        return values.all(tx, ref, document).stream().map(row -> open(vault, row)).toList();
    }

    /**
     * The column with the document is readable, so somebody with the database can change it. The
     * locked content says which document is the right one.
     */
    private ValueSet open(OpenVault vault, LockedValueSet row) {
        ValueSetContentV1 content = records.open(vault, FORMAT, row.record());
        if (!content.documentId().equals(row.documentId().value())) {
            throw new Refusal(ErrorCode.INTERNAL_ERROR);
        }
        return new ValueSet(row.record().version(), content);
    }
}
