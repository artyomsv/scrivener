package docvault.service.content;

import docvault.service.db.Tx;
import docvault.service.document.DocumentContentV1;
import docvault.service.document.DocumentFormat;
import docvault.service.document.DocumentId;
import docvault.service.document.UploadId;
import docvault.service.document.ValueSetFormat;
import docvault.service.document.ValueSetId;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.document.dao.ValueSetDao;
import docvault.service.period.FilingContentV1;
import docvault.service.period.FilingFormat;
import docvault.service.period.FilingId;
import docvault.service.period.FrozenFilingFormat;
import docvault.service.period.FrozenFilingId;
import docvault.service.period.PeriodId;
import docvault.service.period.dao.FilingDao;
import docvault.service.period.dao.FrozenFilingDao;
import docvault.service.period.dao.PeriodDao;
import docvault.service.session.TestMemory;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * A kind of locked record that has another row than the vault above it.
 *
 * @param column the readable column with the ID of the row above
 * @param below the content of a record below this row
 */
record BelowRow<T>(
        RecordFormat<T> format, String column, Function<UUID, T> below, Add row, Add parentRow) {

    /** For a row that nobody opens. */
    private static final byte[] ANY = {1};

    /** Writes the row with this ID below the other one. */
    interface Add {
        void add(Tx tx, VaultRef vault, UUID id, UUID parent, byte[] locked);
    }

    /** What the database says about a record. */
    record Row(UUID parent, LockedRecord record) {}

    static List<BelowRow<?>> all() {
        return List.of(
                new BelowRow<>(
                        new DocumentFormat(),
                        "upload_id",
                        BelowRow::document,
                        BelowRow::addDocument,
                        (tx, vault, id, none, locked) ->
                                new UploadDao().add(tx, vault, new UploadId(id), locked)),
                new BelowRow<>(
                        new ValueSetFormat(),
                        "document_id",
                        id -> TestValueSet.of(new DocumentId(id), TestValueSet.CONTENT),
                        (tx, vault, id, parent, locked) ->
                                new ValueSetDao()
                                        .add(
                                                tx,
                                                vault,
                                                new ValueSetId(id),
                                                new DocumentId(parent),
                                                1,
                                                locked),
                        BelowRow::addDocumentWithUpload),
                new BelowRow<>(
                        new FilingFormat(),
                        "period_id",
                        id ->
                                new FilingContentV1(
                                        id,
                                        TestContents.FILING.packVersion(),
                                        TestContents.FILING.entries(),
                                        TestContents.FILING.frozenFingerprint()),
                        BelowRow::addFiling,
                        (tx, vault, id, none, locked) ->
                                new PeriodDao().add(tx, vault, new PeriodId(id), locked)),
                new BelowRow<>(
                        new FrozenFilingFormat(),
                        "filing_id",
                        TestFrozenFiling::of,
                        (tx, vault, id, parent, locked) ->
                                new FrozenFilingDao()
                                        .add(
                                                tx,
                                                vault,
                                                new FrozenFilingId(id),
                                                new FilingId(parent),
                                                locked),
                        BelowRow::addFilingWithPeriod));
    }

    T content(UUID parent) {
        return below.apply(parent);
    }

    /** True, as the ways to write a record want it. */
    boolean add(Tx tx, VaultRef vault, UUID id, UUID parent, byte[] locked) {
        row.add(tx, vault, id, parent, locked);
        return true;
    }

    UUID addParent(TestMemory memory, VaultRef vault) {
        UUID id = UUID.randomUUID();
        return memory.vaults.withVault(
                vault.id(),
                (tx, ref, open) -> {
                    parentRow.add(tx, ref, id, UUID.randomUUID(), ANY);
                    return id;
                });
    }

    Row row(Tx tx, UUID id) {
        return tx.one(
                        """
                        SELECT record.%2$s, record.version, record.locked_content,
                               key.locked_key, key.key_epoch
                          FROM vault.%1$s record
                          JOIN vault.data_key key
                            ON key.record_id = record.id AND key.record_type = '%1$s'
                         WHERE record.id = ?
                        """
                                .formatted(this, column),
                        statement -> statement.setObject(1, id),
                        found ->
                                new Row(
                                        found.getObject(1, UUID.class),
                                        new LockedRecord(
                                                id,
                                                found.getInt(2),
                                                found.getBytes(3),
                                                found.getBytes(4),
                                                found.getInt(5))))
                .orElseThrow();
    }

    /** The name of the table. */
    @Override
    public String toString() {
        return format.recordType();
    }

    private static void addDocument(Tx tx, VaultRef vault, UUID id, UUID upload, byte[] locked) {
        new DocumentDao().add(tx, vault, new DocumentId(id), new UploadId(upload), locked);
    }

    private static void addDocumentWithUpload(
            Tx tx, VaultRef vault, UUID id, UUID upload, byte[] locked) {
        new UploadDao().add(tx, vault, new UploadId(upload), locked);
        addDocument(tx, vault, id, upload, locked);
    }

    private static void addFiling(Tx tx, VaultRef vault, UUID id, UUID period, byte[] locked) {
        if (!new FilingDao().add(tx, vault, new FilingId(id), new PeriodId(period), locked)) {
            throw new IllegalStateException("the period has a return already");
        }
    }

    private static void addFilingWithPeriod(
            Tx tx, VaultRef vault, UUID id, UUID period, byte[] locked) {
        new PeriodDao().add(tx, vault, new PeriodId(period), locked);
        addFiling(tx, vault, id, period, locked);
    }

    private static DocumentContentV1 document(UUID upload) {
        DocumentContentV1 known = TestContents.DOCUMENT;
        return new DocumentContentV1(
                upload,
                known.firstPage(),
                known.lastPage(),
                known.name(),
                known.namedByPerson(),
                known.type(),
                known.year(),
                known.person(),
                known.issuer(),
                known.personText(),
                known.documentDate(),
                known.duplicate(),
                known.packId(),
                known.packVersion());
    }
}
