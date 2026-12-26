package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.service.content.TestValueSet;
import docvault.service.db.Binder;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.document.dao.ValueSetDao;
import docvault.service.session.TestMemory;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.NewVersion;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.dao.VaultRef;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Each version of the values has its own row and data key, and the old ones stay readable. */
@Covers({"FR-27", "NFR-05"})
class ValueSetRecordTest {

    private static final ValueSetFormat FORMAT = new ValueSetFormat();
    private static final ValueSetDao VALUES = new ValueSetDao();

    /** The parts and versions of the data keys of the values. */
    private static final String KEYS =
            """
            SELECT coalesce(string_agg(part || ' ' || version, ', ' ORDER BY version), '')
              FROM vault.data_key WHERE record_type = 'value_set'
            """;

    private final TestMemory memory = new TestMemory(1);
    private final LockedRecords records = TestDataKeys.records();

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void aChangeKeepsTheVersionBefore() {
        VaultRef vault = memory.open();
        DocumentId document = addDocument(vault);

        write(vault, document, 1, TestValueSet.CONTENT);
        write(vault, document, 2, TestValueSet.NEXT);

        List<LockedRecord> versions =
                memory
                        .vaults
                        .withVault(vault.id(), (tx, ref, open) -> VALUES.all(tx, ref, document))
                        .stream()
                        .map(LockedValueSet::record)
                        .toList();
        assertEquals(List.of(2, 1), versions.stream().map(LockedRecord::version).toList());
        assertNotEquals(versions.getFirst().id(), versions.getLast().id());
        assertEquals(TestValueSet.NEXT, open(vault, versions.getFirst()));
        assertEquals(TestValueSet.CONTENT, open(vault, versions.getLast()));
        assertEquals("values 1, values 2", keys(vault));
    }

    private void write(
            VaultRef vault, DocumentId document, int version, ValueSetContentV1 content) {
        ValueSetId id = new ValueSetId(UUID.randomUUID());
        memory.vaults.withVault(
                vault.id(),
                (tx, ref, open) ->
                        records.writeBeside(
                                tx,
                                ref,
                                open,
                                new NewVersion<>(FORMAT, id.value(), version, content),
                                locked -> {
                                    VALUES.add(tx, ref, id, document, version, locked);
                                    return true;
                                }));
    }

    private ValueSetContentV1 open(VaultRef vault, LockedRecord record) {
        return memory.vaults.withVault(
                vault.id(), (tx, ref, open) -> records.open(open, FORMAT, record));
    }

    private String keys(VaultRef vault) {
        return memory.users
                .asUser(
                        memory.userOf(vault),
                        tx -> tx.one(KEYS, Binder.NONE, row -> row.getString(1)))
                .orElseThrow();
    }

    private DocumentId addDocument(VaultRef vault) {
        UploadId upload = new UploadId(UUID.randomUUID());
        DocumentId document = new DocumentId(UUID.randomUUID());
        return memory.vaults.withVault(
                vault.id(),
                (tx, ref, open) -> {
                    new UploadDao().add(tx, ref, upload, new byte[] {1});
                    new DocumentDao().add(tx, ref, document, upload, new byte[] {1});
                    return document;
                });
    }
}
