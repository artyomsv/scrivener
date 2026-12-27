package docvault.service.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.NotOpened;
import docvault.crypto.Suite1;
import docvault.service.content.TestContents.Case;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.document.DocumentFormat;
import docvault.service.document.DocumentId;
import docvault.service.document.UploadFormat;
import docvault.service.document.UploadId;
import docvault.service.document.ValueSetFormat;
import docvault.service.document.ValueSetId;
import docvault.service.document.dao.DocumentDao;
import docvault.service.document.dao.UploadDao;
import docvault.service.document.dao.ValueSetDao;
import docvault.service.search.IndexSnapshotFormat;
import docvault.service.search.dao.IndexSnapshotDao;
import docvault.service.session.OpenVault;
import docvault.service.session.TestMemory;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.LockedRecord;
import docvault.service.vault.dao.DataKeyDao;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A copy of the database shows nothing of an upload, a document, its values or the list of the
 * index files, and only the vault key of the same vault opens them.
 */
@Covers("NFR-05")
class StolenRowTest {

    private static final Suite1 SUITE = new Suite1();
    private static final DataKeyDao KEYS = new DataKeyDao();
    private static final UploadDao UPLOADS = new UploadDao();
    private static final DocumentDao DOCUMENTS = new DocumentDao();
    private static final ValueSetDao VALUES = new ValueSetDao();
    private static final IndexSnapshotDao SNAPSHOTS = new IndexSnapshotDao();

    /** Each text of {@link TestContents} starts with it. */
    private static final String MARK =
            HexFormat.of().formatHex("TEST-".getBytes(StandardCharsets.UTF_8));

    /** What the tables know of a record. */
    private interface Table {
        void add(Tx tx, VaultRef vault, UUID id, byte[] bytes);

        LockedRecord one(Tx tx, VaultRef vault, UUID id);
    }

    /** A record type with the content of its sample. */
    record Kind(Case<?> entry, Table table) {

        String type() {
            return entry.format().recordType();
        }

        @Override
        public String toString() {
            return type();
        }
    }

    private final TestMemory memory = new TestMemory(2);

    static List<Kind> kinds() {
        return List.of(
                new Kind(new Case<>(new UploadFormat(), TestContents.UPLOAD), uploads()),
                new Kind(new Case<>(new DocumentFormat(), TestContents.DOCUMENT), documents()),
                new Kind(new Case<>(new ValueSetFormat(), TestValueSet.CONTENT), values()),
                new Kind(
                        new Case<>(new IndexSnapshotFormat(), TestContents.INDEX_SNAPSHOT),
                        snapshots()));
    }

    @AfterEach
    void close() {
        memory.close();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("kinds")
    void onlyTheKeyOfTheVaultOpensTheRow(Kind kind) {
        VaultRef owner = memory.open();
        VaultRef thief = memory.open();
        DataKeyName name = name(kind, owner);
        memory.vaults.withVault(owner.id(), (tx, ref, open) -> add(kind, tx, ref, open, name));

        assertFalse(row(kind, owner).contains(MARK));
        LockedRecord stolen =
                memory.vaults.withVault(
                        owner.id(), (tx, ref, open) -> kind.table().one(tx, ref, name.recordId()));

        assertEquals(kind.entry().content(), read(kind, owner, owner, name, stolen));
        Refusal refusal = assertThrows(Refusal.class, () -> read(kind, owner, thief, name, stolen));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
        assertInstanceOf(NotOpened.class, refusal.getCause());
    }

    /** Else the search above would find nothing in any case. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("kinds")
    void theSearchFindsAContentThatNobodyLocked(Kind kind) {
        VaultRef owner = memory.open();
        byte[] opened = kind.entry().write();
        byte[] bytes = ByteBuffer.allocate(1 + opened.length).put((byte) 1).put(opened).array();
        UUID id = name(kind, owner).recordId();

        memory.vaults.withVault(
                owner.id(),
                (tx, ref, open) -> {
                    kind.table().add(tx, ref, id, bytes);
                    return id;
                });

        assertTrue(row(kind, owner).contains(MARK));
    }

    private static DataKeyName add(
            Kind kind, Tx tx, VaultRef vault, OpenVault open, DataKeyName name) {
        try (KeyBytes key = KeyBytes.random()) {
            byte[] locked = SUITE.lock(key, kind.entry().write(), context(vault, name));
            kind.table().add(tx, vault, name.recordId(), locked);
            KEYS.add(tx, vault, name, open.lockDataKey(name, key));
        }
        return name;
    }

    /** Opens the record of the owner with the open vault of somebody. */
    private Object read(
            Kind kind, VaultRef owner, VaultRef reader, DataKeyName name, LockedRecord record) {
        LockedDataKey row =
                new LockedDataKey(record.id(), name, record.keyEpoch(), record.lockedKey());
        byte[] envelope = record.lockedContent();
        return memory.vaults.withVault(
                reader.id(),
                (tx, ref, open) -> {
                    try (KeyBytes key = open.openDataKey(row)) {
                        byte[] opened = SUITE.open(key, envelope, context(owner, name));
                        return kind.entry().read(envelope[0], opened);
                    } catch (NotOpened e) {
                        throw new IllegalStateException(e);
                    }
                });
    }

    /** All columns of the rows of this vault, as PostgreSQL writes them. */
    private String row(Kind kind, VaultRef vault) {
        String select = "SELECT string_agg(r::text, ' ') FROM vault." + kind.type() + " r";
        return memory.users
                .asUser(
                        memory.userOf(vault),
                        tx -> tx.one(select, Binder.NONE, row -> row.getString(1)))
                .orElseThrow();
    }

    /** A snapshot has the ID of its vault. */
    private static DataKeyName name(Kind kind, VaultRef vault) {
        UUID id = kind.type().equals("index_snapshot") ? vault.id().value() : UUID.randomUUID();
        return new DataKeyName(kind.type(), id, kind.entry().format().part(), 1);
    }

    private static LockContext context(VaultRef vault, DataKeyName name) {
        return new LockContext.Content(
                vault.id().value(),
                name.recordType(),
                name.recordId(),
                name.part(),
                name.version());
    }

    private static Table uploads() {
        return new Table() {

            @Override
            public void add(Tx tx, VaultRef vault, UUID id, byte[] bytes) {
                UPLOADS.add(tx, vault, new UploadId(id), bytes);
            }

            @Override
            public LockedRecord one(Tx tx, VaultRef vault, UUID id) {
                return UPLOADS.one(tx, vault, new UploadId(id)).orElseThrow().record();
            }
        };
    }

    private static Table documents() {
        return new Table() {

            @Override
            public void add(Tx tx, VaultRef vault, UUID id, byte[] bytes) {
                UploadId upload = new UploadId(UUID.randomUUID());
                UPLOADS.add(tx, vault, upload, new byte[] {1});
                DOCUMENTS.add(tx, vault, new DocumentId(id), upload, bytes);
            }

            @Override
            public LockedRecord one(Tx tx, VaultRef vault, UUID id) {
                return DOCUMENTS.one(tx, vault, new DocumentId(id)).orElseThrow().record();
            }
        };
    }

    private static Table values() {
        return new Table() {

            private final DocumentId document = new DocumentId(UUID.randomUUID());

            @Override
            public void add(Tx tx, VaultRef vault, UUID id, byte[] bytes) {
                documents().add(tx, vault, document.value(), new byte[] {1});
                VALUES.add(tx, vault, new ValueSetId(id), document, 1, bytes);
            }

            @Override
            public LockedRecord one(Tx tx, VaultRef vault, UUID id) {
                return VALUES.newest(tx, vault, document).orElseThrow().record();
            }
        };
    }

    private static Table snapshots() {
        return new Table() {

            @Override
            public void add(Tx tx, VaultRef vault, UUID id, byte[] bytes) {
                assertTrue(SNAPSHOTS.add(tx, vault, 256, bytes));
            }

            @Override
            public LockedRecord one(Tx tx, VaultRef vault, UUID id) {
                return SNAPSHOTS.one(tx, vault).orElseThrow().record();
            }
        };
    }
}
