package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.storage.ObjectName;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The question for orphans finds one planted orphan of each kind, also in a table that nobody knew
 * when the question was written. Else an empty answer after a deletion would say nothing.
 */
@Covers({"FR-10", "NFR-55"})
class OrphansTest {

    private static final String FILE = "00000000-0000-4000-8000-0000000000f0";

    /**
     * Two vaults. The first one has an upload with a document, its values and its file, each with a
     * data key. The new table stands for one of a later step. No trigger and no foreign key looks
     * at these rows, as after a fault.
     */
    private static final String ROWS =
            """
            CREATE TABLE vault.test_paper (id UUID, vault_id UUID, document_id UUID,
                                           locked_content BYTEA);
            ALTER TABLE vault.data_key DROP CONSTRAINT data_key_type_ck;
            INSERT INTO vault.app_user (sub, log_user_id)
            SELECT sub, gen_random_uuid() FROM unnest(ARRAY['TEST-a', 'TEST-b']) AS sub;
            INSERT INTO vault.vault (id, owner_sub)
            VALUES ('00000000-0000-4000-8000-000000000001', 'TEST-a'),
                   ('00000000-0000-4000-8000-000000000002', 'TEST-b');
            INSERT INTO vault.upload (id, vault_id, locked_content)
            VALUES ('00000000-0000-4000-8000-00000000000a',
                    '00000000-0000-4000-8000-000000000001', '\\x01');
            INSERT INTO vault.document (id, vault_id, upload_id, locked_content)
            SELECT '00000000-0000-4000-8000-00000000000b', vault_id, id, '\\x01'
              FROM vault.upload;
            INSERT INTO vault.value_set (id, vault_id, document_id, version, locked_content)
            SELECT '00000000-0000-4000-8000-00000000000c', vault_id, id, 1, '\\x01'
              FROM vault.document;
            INSERT INTO vault.test_paper (id, vault_id, document_id, locked_content)
            SELECT '00000000-0000-4000-8000-00000000000d', vault_id, id, '\\x01'
              FROM vault.document;
            INSERT INTO vault.stored_object (id, vault_id, object_name, owner_type, owner_id, kind,
                                             padded_bytes, state, stored_at)
            SELECT '00000000-0000-4000-8000-00000000000e', vault_id,
                   '00000000-0000-4000-8000-0000000000f0', 'upload', id, 'UPLOAD_FILE', 256,
                   'STORED', 'epoch'
              FROM vault.upload;
            INSERT INTO vault.data_key (id, vault_id, record_type, record_id, part, version, epoch,
                                        locked_key)
            SELECT gen_random_uuid(), '00000000-0000-4000-8000-000000000001', type, id::uuid,
                   'content', 1, 1, '\\x01'
              FROM (VALUES ('upload', '00000000-0000-4000-8000-00000000000a'),
                           ('document', '00000000-0000-4000-8000-00000000000b'),
                           ('value_set', '00000000-0000-4000-8000-00000000000c'),
                           ('test_paper', '00000000-0000-4000-8000-00000000000d'),
                           ('stored_object', '00000000-0000-4000-8000-00000000000e'))
                     AS k (type, id);
            """;

    private static final String NOBODY_LOOKS = "SET session_replication_role = replica; ";

    private RestoredDatabase database;

    @BeforeEach
    void copyTheTables() throws Exception {
        database = RestoredDatabase.copy("test_orphans");
        plant(ROWS);
        assertEquals(List.of(), Orphans.in(this::ask));
    }

    @AfterEach
    void drop() throws Exception {
        database.drop();
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "DELETE FROM vault.value_set"
                        + "|vault.data_key.record_id points to no vault.value_set: 1",
                "DELETE FROM vault.test_paper"
                        + "|vault.data_key.record_id points to no vault.test_paper: 1",
                "DELETE FROM vault.stored_object"
                        + "|vault.data_key.record_id points to no vault.stored_object: 1",
                "UPDATE vault.stored_object SET state = 'DELETE_PENDING', delete_after = 'epoch'"
                        + "|vault.data_key.record_id points to no vault.stored_object: 1",
                "UPDATE vault.data_key SET record_type = 'test_none' WHERE record_type = 'upload'"
                        + "|vault.data_key.record_id names the table vault.test_none, which is not"
                        + " there;vault.upload has a row without a data key: 1",
                "UPDATE vault.data_key SET vault_id = '00000000-0000-4000-8000-000000000002'"
                        + " WHERE record_type = 'document'"
                        + "|vault.data_key.record_id points to no vault.document: 1"
                        + ";vault.document has a row without a data key: 1"
            })
    void aDataKeyWithoutItsRecordIsFound(String fault, String orphans) throws Exception {
        assertFound(fault, orphans);
    }

    @ParameterizedTest
    @CsvSource({"document", "stored_object", "test_paper", "upload", "value_set"})
    void aRecordWithoutADataKeyIsFound(String table) throws Exception {
        assertFound(
                "DELETE FROM vault.data_key WHERE record_type = '" + table + "'",
                "vault." + table + " has a row without a data key: 1");
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "UPDATE vault.stored_object SET owner_id = gen_random_uuid()"
                        + "|vault.stored_object.owner_id points to no vault.upload: 1",
                "UPDATE vault.test_paper SET document_id = gen_random_uuid()"
                        + "|vault.test_paper.document_id points to no vault.document: 1",
                "ALTER TABLE vault.test_paper ADD COLUMN made_by UUID"
                        + "|vault.test_paper.made_by has no rule"
            })
    void aPointerToADeletedRowIsFound(String fault, String orphans) throws Exception {
        assertFound(fault, orphans);
    }

    @Test
    void aFileWithoutARowAndARowWithoutItsFileAreFound() throws Exception {
        ObjectName file = new ObjectName(UUID.fromString(FILE));

        assertEquals(List.of(), Orphans.inStorage(this::ask, List.of(file)));
        assertEquals(
                List.of("a file without a row"),
                Orphans.inStorage(this::ask, List.of(file, ObjectName.random())));
        assertEquals(
                List.of("a stored row without its file"), Orphans.inStorage(this::ask, List.of()));
    }

    /** An exception that nobody needs any more could hide a new column with the same name. */
    @Test
    void eachExceptionNamesAColumnWithoutAForeignKey() throws Exception {
        assertEquals(Set.of(), Orphans.exceptionsWithoutUse(this::ask));

        plant("ALTER TABLE vault.idempotency_key DROP COLUMN record_id");

        assertEquals(
                Set.of("vault.idempotency_key.record_id"), Orphans.exceptionsWithoutUse(this::ask));
    }

    /**
     * @param orphans with ";" between two
     */
    private void assertFound(String fault, String orphans) throws Exception {
        plant(fault);

        assertEquals(List.of(orphans.split(";")), Orphans.in(this::ask).stream().sorted().toList());
    }

    private void plant(String sql) throws IOException, InterruptedException {
        database.ask(NOBODY_LOOKS + sql);
    }

    private List<String> ask(String sql) throws IOException, InterruptedException {
        return database.ask(sql).lines().toList();
    }
}
