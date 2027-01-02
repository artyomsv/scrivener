package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.ExportedRows;
import docvault.service.document.ListedPapers;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.vault.TestPersons;
import io.quarkus.arc.ClientProxy;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-DOC-21: what the lists of part 1 say when something is lost (docs/spec/05, section 18.2). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-09")
class ExportListsTest extends PartWork {

    private static final String BROKEN_VAULT =
            """
            UPDATE vault.vault
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE id = (SELECT vault_id FROM vault.upload WHERE id = ?)
            """;

    @Inject ListedPapers papers;

    /** The data key was open already, and the file is still in S3. All files must agree. */
    @Test
    void anUploadThatIsDeletedBeforeTheListsIsInNoFile() throws Exception {
        Ids gone = small();
        UUID export = planned(gone, small());
        QuarkusMock.installMockForType(
                ExportedRows.without(ClientProxy.unwrap(papers), gone.upload()),
                ListedPapers.class);

        TestZip zip = loaded(export);

        assertEquals(List.of(SECOND, "missing.csv", "SHA256SUMS"), zip.namesAfterTheTables());
        assertEquals(
                "\"number\";\"name\";\"reason\"\r\n1;;\"deleted\"\r\n", zip.text("missing.csv"));
        assertEquals(Map.of(gone.upload().toString(), "deleted"), ExportTablesTest.reasons(zip));
        assertEquals(1, new JsonObject(zip.text("export.json")).getInteger("originals"));
        zip.assertSums();
        assertNothingIsLeft();
    }

    /** Part 1 opens only its own keys. So README.txt says: look into each part. */
    @Test
    void aKeyThatALaterPartLostIsNamedThere() throws Exception {
        Ids first = small();
        Ids lost = small();
        UUID export = TestExports.add(plans, sub, List.of(first.upload(), lost.upload()), 1);
        change(ExportPartMissingTest.BROKEN_KEY, lost.upload());

        TestZip one = loaded(export, 1);
        TestZip two = loaded(export, 2);

        assertEquals(Map.of(), ExportTablesTest.reasons(one));
        assertFalse(one.names().contains("missing.csv"), one.names()::toString);
        assertEquals(List.of("missing.csv", "SHA256SUMS"), two.names());
        assertTrue(two.text("missing.csv").contains("2;\"TEST-letter.pdf\";\"file_damaged\""));
        two.assertSums();
    }

    /** Nobody can read the names of the persons any more. The table is there, with the ID. */
    @Test
    void aDamagedListOfPersonsLeavesTheId() throws Exception {
        UUID person = users.asUser(sub, TestPersons::add);
        Ids ids =
                users.asUser(
                        sub,
                        tx -> ExportedRows.addRead(tx, storage.memory, ReadingPack.LETTER, person));
        change(BROKEN_VAULT, ids.upload());

        Map<String, String> row = ExportTablesTest.rowOf(loaded(planned(ids)), ids.document());

        assertEquals(person.toString(), row.get("person"));
        assertEquals(person.toString(), row.get("person_id"));
        assertEquals("not_checked", row.get("person_state"));
        assertEquals(ExportedRows.NAME, row.get("name"));
    }
}
