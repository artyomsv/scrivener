package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.content.TestValueSet;
import docvault.service.db.Binder;
import docvault.service.db.RowLocks;
import docvault.service.db.Tx;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.document.dao.ValueSetDao;
import docvault.service.session.TestMemory;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.LockedRecords;
import docvault.service.vault.TestDataKeys;
import docvault.service.vault.Vaults;
import docvault.service.vault.dao.VaultDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Each version of the values has its own row and data key, and belongs to one document. */
@Covers({"FR-27", "NFR-05"})
class ValueSetRecordTest {

    private static final ValueSetDao ROWS = new ValueSetDao();
    private static final Vaults VAULTS = new Vaults(new VaultDao());

    /** The parts and versions of the data keys of the values. */
    private static final String KEYS =
            """
            SELECT coalesce(string_agg(part || ' ' || version, ', ' ORDER BY version), '')
              FROM vault.data_key WHERE record_type = 'value_set'
            """;

    private final TestMemory memory = new TestMemory(1);
    private final LockedRecords records = TestDataKeys.records();
    private final ValueSets values = new ValueSets(VAULTS, records, ROWS);

    @AfterEach
    void close() {
        memory.close();
    }

    @Test
    void aChangeKeepsTheVersionBefore() {
        VaultRef vault = memory.open();
        DocumentId document = addDocument(vault);
        ValueSetContentV1 first = TestValueSet.of(document, TestValueSet.CONTENT);
        ValueSetContentV1 second = TestValueSet.of(document, TestValueSet.NEXT);

        add(vault, 1, first);
        add(vault, 2, second);

        assertEquals(
                List.of(new ValueSet(2, second), new ValueSet(1, first)),
                memory.vaults.withVault(
                        vault.id(), (tx, ref, open) -> values.all(tx, ref, open, document)));
        assertEquals(new ValueSet(2, second), newest(vault, document));
        assertEquals("values 1, values 2", keys(vault));
    }

    /**
     * Somebody has the rights of the app in the database, but no key. The row opens below the other
     * document too, so only the comparison sees that it is the wrong one.
     */
    @Test
    void valuesBelowAnotherDocumentAreRefused() {
        VaultRef vault = memory.open();
        DocumentId document = addDocument(vault);
        DocumentId other = addDocument(vault);
        add(vault, 1, TestValueSet.of(document, TestValueSet.CONTENT));

        memory.vaults.withVault(vault.id(), (tx, ref, open) -> move(tx, ref, document, other));

        ValueSetContentV1 moved =
                memory.vaults.withVault(
                        vault.id(),
                        (tx, ref, open) ->
                                records.openBelow(
                                        open,
                                        new ValueSetFormat(),
                                        row(tx, ref, other),
                                        document.value()));
        assertEquals(document.value(), moved.documentId());
        Refusal refusal = assertThrows(Refusal.class, () -> newest(vault, other));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
    }

    /**
     * The deletion holds the row of the vault and then wants the document. A writer that held the
     * document already would wait for the vault, and the database would stop one of them.
     */
    @Test
    void theWriterTakesTheVaultBeforeTheDocument() {
        VaultRef vault = memory.open();
        DocumentId document = addDocument(vault);
        ValueSetContentV1 content = TestValueSet.of(document, TestValueSet.CONTENT);
        AtomicInteger tries = new AtomicInteger();

        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            Future<Boolean> writer =
                    memory.users.with(
                            memory.userOf(vault),
                            (tx, ref) -> {
                                VAULTS.holdRow(tx, ref);
                                Future<Boolean> started =
                                        thread.submit(() -> add(vault, content, tries));
                                RowLocks.untilOneWaits();
                                new DocumentDao().delete(tx, ref, document);
                                return started;
                            });

            ExecutionException fault = assertThrows(ExecutionException.class, writer::get);
            assertEquals(ErrorCode.NOT_FOUND, ((Refusal) fault.getCause()).code());
        }
        // The service repeats a transaction that the database stopped.
        assertEquals(1, tries.get());
    }

    private static boolean move(Tx tx, VaultRef vault, DocumentId from, DocumentId to) {
        LockedRecord record = row(tx, vault, from);
        tx.update(
                "DELETE FROM vault.value_set WHERE id = ?",
                statement -> statement.setObject(1, record.id()));
        ROWS.add(
                tx,
                vault,
                new ValueSetId(record.id()),
                to,
                record.version(),
                record.lockedContent());
        return true;
    }

    private static LockedRecord row(Tx tx, VaultRef vault, DocumentId document) {
        return ROWS.newest(tx, vault, document).orElseThrow().record();
    }

    private boolean add(VaultRef vault, ValueSetContentV1 content, AtomicInteger tries) {
        return memory.vaults.withVault(
                vault.id(),
                (tx, ref, open) -> {
                    tries.incrementAndGet();
                    values.add(tx, ref, open, 1, content);
                    return true;
                });
    }

    private void add(VaultRef vault, int version, ValueSetContentV1 content) {
        memory.vaults.withVault(
                vault.id(),
                (tx, ref, open) -> {
                    values.add(tx, ref, open, version, content);
                    return version;
                });
    }

    private ValueSet newest(VaultRef vault, DocumentId document) {
        return memory.vaults
                .withVault(vault.id(), (tx, ref, open) -> values.newest(tx, ref, open, document))
                .orElseThrow();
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
