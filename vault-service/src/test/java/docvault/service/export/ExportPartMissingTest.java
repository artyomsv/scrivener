package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.Originals;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadRows;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-20: an original of the plan that the part cannot have is named with its reason, and the
 * others are there (docs/spec/05, section 18.2).
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-09")
class ExportPartMissingTest extends PartWork {

    private static final String BROKEN_RECORD =
            """
            UPDATE vault.upload
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE id = ?
            """;

    private static final String BROKEN_KEY =
            """
            UPDATE vault.data_key
               SET locked_key = set_byte(locked_key, 20, get_byte(locked_key, 20) # 1)
             WHERE record_type = 'stored_object'
               AND record_id = (SELECT id FROM vault.stored_object WHERE owner_id = ?)
            """;

    private static final String NO_KEY =
            """
            DELETE FROM vault.data_key
             WHERE record_type = 'stored_object'
               AND record_id = (SELECT id FROM vault.stored_object WHERE owner_id = ?)
            """;

    private static final String OTHER_FORMAT =
            "UPDATE vault.stored_object SET format_version = 2 WHERE owner_id = ?";

    @Test
    void aDeletedUploadIsNamed() throws Exception {
        Ids ids = small();
        UUID export = planned(ids, small());

        assertEquals(204, deleted(browser, ids).statusCode());

        assertMissing(export, ";\"deleted\"");
    }

    /** The scan found a virus after the plan. The file is in S3, and nobody gets it. */
    @Test
    void aBlockedUploadIsNamed() throws Exception {
        UUID export = planned(small(ReadingState.BLOCKED), small());

        assertMissing(export, "\"TEST-letter.pdf\";\"virus_found\"");
        assertEquals(1, keys.all(), "the blocked file has no open key");
    }

    @Test
    void aRecordThatDoesNotOpenIsNamed() throws Exception {
        Ids ids = small();
        UUID export = planned(ids, small());
        change(BROKEN_RECORD, ids);

        assertMissing(export, ";\"record_content_damaged\"");
    }

    @Test
    void aFileWithADamagedKeyIsNamed() throws Exception {
        Ids ids = small();
        UUID export = planned(ids, small());
        change(BROKEN_KEY, ids);

        assertMissing(export, "\"TEST-letter.pdf\";\"file_damaged\"");
    }

    @Test
    void aFileWithoutItsKeyIsNamed() throws Exception {
        Ids ids = small();
        UUID export = planned(ids, small());
        change(NO_KEY, ids);

        assertMissing(export, "\"TEST-letter.pdf\";\"file_damaged\"");
    }

    /** S3 says that it has no such file, but the database has it. */
    @Test
    void aLostFileIsNamed() throws Exception {
        Ids ids = small();
        UUID export = planned(ids, small());
        storage.memory.files.remove(UploadRows.fileName(users, sub, ids.upload().toString()));

        assertMissing(export, "\"TEST-letter.pdf\";\"file_damaged\"");
        assertEquals("0", Originals.alarmsOf(users, sub, ids.upload()));
    }

    @Test
    void aFileWithAnotherFormatThanItsRowIsNamed() throws Exception {
        Ids ids = small();
        UUID export = planned(ids, small());
        change(OTHER_FORMAT, ids);

        assertMissing(export, "\"TEST-letter.pdf\";\"file_damaged\"");
        assertEquals("1", Originals.alarmsOf(users, sub, ids.upload()));
    }

    /** S3 says that the file is too long and gives no byte of it. Somebody changed it. */
    @Test
    void aFileThatIsLongerThanItsRowIsNamed() throws Exception {
        assertAnotherSizeIsNamed(1);
    }

    @Test
    void aFileThatIsShorterThanItsRowIsNamed() throws Exception {
        assertAnotherSizeIsNamed(-1);
    }

    private void assertAnotherSizeIsNamed(int more) throws Exception {
        Ids ids = small();
        UUID export = planned(ids, small());
        Originals.resize(storage.memory, users, sub, ids, more);

        assertMissing(export, "\"TEST-letter.pdf\";\"file_damaged\"");
        assertEquals("1", Originals.alarmsOf(users, sub, ids.upload()));
    }

    /** The first bytes are at the browser. The service sees the size before it begins the file. */
    @Test
    void aLongerFileBehindAGoodOneDoesNotCutThePart() throws Exception {
        Ids longer = small();
        UUID export = planned(large(2_500_000), longer);
        Originals.resize(storage.memory, users, sub, longer, 1);

        TestZip zip = loaded(export);

        assertEquals(List.of(FIRST, "missing.csv", "SHA256SUMS"), zip.names());
        assertEquals("1", Originals.alarmsOf(users, sub, longer.upload()));
        zip.assertSums();
        assertNothingIsLeft();
    }

    /** The first original of two is missing for this reason, and the second one is there. */
    private void assertMissing(UUID export, String nameAndReason) throws Exception {
        TestZip zip = loaded(export);

        assertEquals(List.of(SECOND, "missing.csv", "SHA256SUMS"), zip.names());
        assertEquals(
                "\"number\";\"name\";\"reason\"\r\n1;" + nameAndReason + "\r\n",
                zip.text("missing.csv"));
        assertEquals(UploadRows.CONTENT, zip.text(SECOND));
        zip.assertSums();
        assertNothingIsLeft();
    }

    private void change(String statement, Ids ids) {
        int changed =
                users.asUser(
                        sub, tx -> tx.update(statement, row -> row.setObject(1, ids.upload())));
        assertEquals(1, changed);
    }
}
