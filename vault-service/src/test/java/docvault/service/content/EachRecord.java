package docvault.service.content;

import docvault.crypto.NotOpened;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import docvault.service.document.DocumentId;
import docvault.service.document.DocumentRows;
import docvault.service.document.ValueSetFormat;
import docvault.service.document.ValueSetId;
import docvault.service.document.dao.ValueSetDao;
import docvault.service.period.FilingId;
import docvault.service.period.TestPeriods;
import docvault.service.search.IndexSnapshotFormat;
import docvault.service.search.dao.IndexSnapshotDao;
import docvault.service.storage.ObjectStore;
import docvault.service.vault.DataKeyName;
import docvault.service.vault.LockedDataKey;
import docvault.service.vault.TestKeys;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/** One locked record of each kind in a vault of {@link TestKeys}, and the way to open them all. */
public final class EachRecord {

    /** From the catalog, so a new kind of record is missing here until a test makes one. */
    private static final String KINDS =
            """
            SELECT table_name::text FROM information_schema.columns
             WHERE table_schema = 'vault' AND column_name = 'locked_content'
            """;

    private EachRecord() {}

    /** Gives the document, whose original file is in the storage. */
    public static UUID add(Tx tx, ObjectStore files) {
        VaultRef vault = TestVaults.mine(tx);
        UUID document = DocumentRows.addWithFile(tx, files).document();
        addValues(tx, vault, new DocumentId(document));
        FilingId filing = TestPeriods.addFiling(tx);
        TestPeriods.addFrozenCopy(tx, filing);
        byte[] snapshot =
                TestKeys.lockNew(
                        tx,
                        vault,
                        new IndexSnapshotFormat(),
                        vault.id().value(),
                        TestContents.INDEX_SNAPSHOT);
        new IndexSnapshotDao().add(tx, vault, 256, snapshot);
        TestKeys.nameTheCode(tx, "TEST-label");
        return document;
    }

    private static void addValues(Tx tx, VaultRef vault, DocumentId document) {
        UUID id = UUID.randomUUID();
        byte[] locked =
                TestKeys.lockNew(
                        tx,
                        vault,
                        new ValueSetFormat(),
                        id,
                        TestValueSet.of(document, TestValueSet.CONTENT));
        new ValueSetDao().add(tx, vault, new ValueSetId(id), document, 1, locked);
    }

    /** Each table of the database that has locked records. */
    public static Set<String> kinds(Tx tx) {
        return new TreeSet<>(tx.list(KINDS, Binder.NONE, row -> row.getString(1)));
    }

    /**
     * Opens each record of this user.
     *
     * @return for each kind the IDs of its records and a digest of what was in them
     */
    public static Map<String, List<String>> opened(Tx tx) {
        VaultRef vault = TestVaults.mine(tx);
        Map<String, List<String>> opened = new TreeMap<>();
        for (TestContents.Case<?> kind : TestContents.all()) {
            String table = kind.format().recordType();
            String id = table.equals("index_snapshot") ? "vault_id" : "id";
            List<String> records =
                    tx.list(rows(table, id), Binder.NONE, row -> open(vault, kind, row));
            if (!records.isEmpty()) {
                opened.put(table, records);
            }
        }
        return opened;
    }

    private static String rows(String table, String id) {
        return """
        SELECT k.id, k.record_id, k.version, k.epoch, k.locked_key, r.locked_content
          FROM vault.data_key k
          JOIN vault.%1$s r ON k.record_id = r.%2$s
         WHERE k.record_type = '%1$s'
         ORDER BY k.record_id, k.version
        """
                .formatted(table, id);
    }

    private static String open(VaultRef vault, TestContents.Case<?> kind, ResultSet row)
            throws SQLException {
        UUID id = row.getObject("record_id", UUID.class);
        DataKeyName name =
                new DataKeyName(
                        kind.format().recordType(),
                        id,
                        kind.format().part(),
                        row.getInt("version"));
        LockedDataKey key =
                new LockedDataKey(
                        row.getObject("id", UUID.class),
                        name,
                        row.getInt("epoch"),
                        row.getBytes("locked_key"));
        byte[] locked = row.getBytes("locked_content");
        try {
            byte[] content = TestKeys.open(vault, key, locked);
            kind.read(locked[0], content);
            return id + " " + Arrays.hashCode(content);
        } catch (NotOpened e) {
            throw new IllegalStateException(kind + " " + id + " does not open", e);
        }
    }
}
