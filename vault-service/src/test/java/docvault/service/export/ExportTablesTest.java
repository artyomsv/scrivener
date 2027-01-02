package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.ExportedRows;
import docvault.service.document.Originals;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadRows;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.pack.ReadingPack;
import docvault.service.vault.TestPersons;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** T-DOC-21: the files of part 1 that list the content (docs/spec/05, section 18.2). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-09", "FR-90", "NFR-62"})
class ExportTablesTest extends PartWork {

    private static final String DOCUMENTS = "data/documents.csv";

    private static final String BROKEN_DOCUMENT =
            """
            UPDATE vault.document
               SET locked_content = set_byte(locked_content, 20, get_byte(locked_content, 20) # 1)
             WHERE id = ?
            """;

    private TestZip part(UUID export, int number) throws Exception {
        HttpResponse<byte[]> answer = browser.download(TestExports.pathOf(export, number));
        assertEquals(200, answer.statusCode());
        return TestZip.of(answer.body());
    }

    private static Map<String, String> rowOf(TestZip zip, UUID document) {
        return CsvRows.of(zip.text(DOCUMENTS)).stream()
                .filter(row -> row.get("document").equals(document.toString()))
                .collect(Collectors.collectingAndThen(Collectors.toList(), List::getFirst));
    }

    /** The reason of each upload without an original, by its ID. */
    private static Map<String, String> reasons(TestZip zip) {
        JsonArray skipped = new JsonObject(zip.text("export.json")).getJsonArray("skipped");
        return IntStream.range(0, skipped.size())
                .mapToObj(skipped::getJsonObject)
                .collect(
                        Collectors.toMap(
                                one -> one.getString("upload"), one -> one.getString("reason")));
    }

    @Test
    void eachRowNamesAFileThatItsPartHas() throws Exception {
        List<Ids> ids = List.of(small(), small(), small());
        ids.forEach(one ->
                users.asUser(
                        sub, tx -> ExportedRows.addNamed(tx, one.upload(), "TEST-second-paper")));
        UUID export = TestExports.add(plans, sub, ids.stream().map(Ids::upload).toList(), 2);
        List<TestZip> parts = List.of(part(export, 1), part(export, 2));

        List<Map<String, String>> rows = CsvRows.of(parts.getFirst().text(DOCUMENTS));

        assertEquals(6, rows.size());
        for (Map<String, String> row : rows) {
            TestZip part = parts.get(Integer.parseInt(row.get("part")) - 1);
            assertTrue(part.names().contains(row.get("original")), row::toString);
            assertEquals("", row.get("original_missing"));
        }
        // The oldest upload is the first one, as in the plan.
        assertEquals(
                List.of(
                        "originals/00001_TEST-letter.pdf",
                        "originals/00002_TEST-letter.pdf",
                        "originals/00003_TEST-letter.pdf"),
                rows.stream().map(row -> row.get("original")).distinct().toList());
        parts.getFirst().assertSums();
        assertEquals(
                List.of("originals/00003_TEST-letter.pdf", "SHA256SUMS"), parts.getLast().names());
    }

    /** With the names of the person and of the type, and with the state of each property. */
    @Test
    void aRowHasWhatThePersonSees() throws Exception {
        UUID person = users.asUser(sub, TestPersons::add);
        Ids ids =
                users.asUser(
                        sub,
                        tx -> ExportedRows.addRead(tx, storage.memory, ReadingPack.LETTER, person));

        Map<String, String> row = rowOf(loaded(planned(ids)), ids.document());

        assertFalse(row.remove("uploaded_utc").isEmpty());
        assertEquals(
                Map.ofEntries(
                        Map.entry("document", ids.document().toString()),
                        Map.entry("name", ExportedRows.NAME),
                        Map.entry("part", "1"),
                        Map.entry("original", "originals/00001_TEST-letter.pdf"),
                        Map.entry("original_missing", ""),
                        Map.entry("first_page", "1"),
                        Map.entry("last_page", "2"),
                        Map.entry("type", "TEST-Brief"),
                        Map.entry("type_state", "checked"),
                        Map.entry("year", "1970"),
                        Map.entry("year_state", "differs"),
                        Map.entry("person", "TEST-person"),
                        Map.entry("person_state", "not_checked"),
                        Map.entry("person_on_paper", ExportedRows.ON_PAPER),
                        Map.entry("issuer", ExportedRows.ISSUER),
                        Map.entry("issuer_state", "unclear"),
                        Map.entry("document_date", "1970-01-01"),
                        Map.entry("document_date_state", "not_checked"),
                        Map.entry("problem", "")),
                row);
    }

    /** An unknown type and a damaged list of persons leave the ID. Nothing gets lost in silence. */
    @Test
    void aNameThatNobodyKnowsIsItsId() throws Exception {
        UUID person = UUID.randomUUID();
        Ids ids =
                users.asUser(
                        sub,
                        tx -> ExportedRows.addRead(tx, storage.memory, "TEST-old.type", person));

        Map<String, String> row = rowOf(loaded(planned(ids)), ids.document());

        assertEquals("TEST-old.type", row.get("type"));
        assertEquals(person.toString(), row.get("person"));
    }

    @Test
    void eachUploadThatIsNotInTheExportIsNamedWithItsReason() throws Exception {
        Ids good = small();
        Ids damaged = small();
        Ids deleted = small();
        Ids lost = small();
        UUID export = planned(good, deleted, lost);
        Ids blocked = small(ReadingState.BLOCKED);
        UUID onItsWay = users.asUser(sub, UploadRows::announce);
        Ids later = small();
        change(BROKEN_UPLOAD, damaged.upload());
        assertEquals(204, deleted(browser, deleted).statusCode());
        Originals.change(storage.memory, users, sub, lost, 20);
        // This try sees that the file is changed, and its table was written before.
        loaded(export);

        TestZip zip = loaded(export);

        assertEquals(
                Map.of(
                        damaged.upload().toString(), "record_content_damaged",
                        deleted.upload().toString(), "deleted",
                        lost.upload().toString(), "file_damaged",
                        blocked.upload().toString(), "virus_found",
                        onItsWay.toString(), "not_complete",
                        later.upload().toString(), "after_plan"),
                reasons(zip));
        assertEquals("record_content_damaged", missingOf(zip, damaged));
        assertEquals("file_damaged", missingOf(zip, lost));
        assertEquals("virus_found", missingOf(zip, blocked));
        assertEquals("after_plan", missingOf(zip, later));
        assertEquals("", missingOf(zip, good));
        assertTrue(zip.text("README.txt").contains("Uploads ohne Original:               6\r\n"));
        assertTrue(zip.text("README.txt").contains("Uploads without an original:         6\r\n"));
        assertEquals(1, new JsonObject(zip.text("export.json")).getInteger("originals"));
    }

    private static String missingOf(TestZip zip, Ids ids) {
        Map<String, String> row = rowOf(zip, ids.document());
        assertEquals(row.get("original_missing").isEmpty(), !row.get("original").isEmpty());
        return row.get("original_missing");
    }

    /** Its readable column can name a wrong upload, so the row names no file. */
    @Test
    void aDocumentThatDoesNotOpenHasItsRow() throws Exception {
        Ids ids = small();
        change(BROKEN_DOCUMENT, ids.document());

        TestZip zip = loaded(planned(ids));

        Map<String, String> row = rowOf(zip, ids.document());
        assertEquals("record_content_damaged", row.get("problem"));
        assertEquals("", row.get("original"));
        assertEquals("", row.get("name"));
        assertEquals(Map.of(), reasons(zip));
    }

    @Test
    void theNumbersOfTheJsonFileCanBeCompared() throws Exception {
        List<UUID> uploads = List.of(small().upload(), small().upload(), small().upload());
        UUID export = TestExports.add(plans, sub, uploads, 2);

        JsonObject info = new JsonObject(part(export, 1).text("export.json"));

        assertEquals(1, info.getInteger("formatVersion"));
        assertEquals("local", info.getString("appVersion"));
        assertTrue(info.getString("createdAt").endsWith("Z"), info::encode);
        assertEquals(3, info.getInteger("originals"));
        assertEquals(3, info.getInteger("documents"));
        assertEquals(new JsonArray(), info.getJsonArray("skipped"));
        assertEquals(
                new JsonArray()
                        .add(
                                new JsonObject()
                                        .put("number", 1)
                                        .put("plannedOriginals", 2)
                                        .put("bytes", 2)
                                        .put("firstNumber", 1)
                                        .put("lastNumber", 2))
                        .add(
                                new JsonObject()
                                        .put("number", 2)
                                        .put("plannedOriginals", 1)
                                        .put("bytes", 1)
                                        .put("firstNumber", 3)
                                        .put("lastNumber", 3)),
                info.getJsonArray("parts"));
        assertFalse(info.encode().contains(sub), info::encode);
    }

    @Test
    void aTextThatASpreadsheetCouldRunIsOnlyAText() throws Exception {
        Ids ids = small();
        UUID named =
                users.asUser(
                        sub,
                        tx -> ExportedRows.addNamed(tx, ids.upload(), "=1+1;\"TEST\"\u202Efdp"));

        TestZip zip = loaded(planned(ids));

        assertTrue(zip.text(DOCUMENTS).contains("\"'=1+1;\"\"TEST\"\"_fdp\""));
        assertEquals("'=1+1;\"TEST\"_fdp", rowOf(zip, named).get("name"));
    }

    /** Also the requests for a file that somebody changed and for a record that does not open. */
    @Test
    void noLogHoldsAValueOfTheTables() throws Exception {
        UUID person = users.asUser(sub, TestPersons::add);
        Ids read =
                users.asUser(
                        sub,
                        tx -> ExportedRows.addRead(tx, storage.memory, ReadingPack.LETTER, person));
        Ids damaged = small();
        UUID export = planned(read, damaged);
        change(BROKEN_UPLOAD, damaged.upload());
        List<TestZip> zips = new ArrayList<>();

        List<JsonObject> log =
                LogLines.ofRequests(() -> {
                    try {
                        zips.add(loaded(export));
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });

        assertNamesNothing(log, export, read, damaged);
        String tables = zips.getFirst().text(DOCUMENTS);
        List<String> values =
                List.of(
                        ExportedRows.NAME,
                        ExportedRows.ISSUER,
                        ExportedRows.ON_PAPER,
                        "TEST-person",
                        "TEST-Brief",
                        read.document().toString(),
                        person.toString());
        for (String value : values.subList(0, 6)) {
            assertTrue(tables.contains(value), value);
        }
        for (String value : values) {
            assertFalse(log.toString().contains(value), log::toString);
        }
    }
}
