package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.content.FilledRecord;
import docvault.service.db.Binder;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentContentV1;
import docvault.service.document.ExportedRows;
import docvault.service.document.UploadContentV1;
import docvault.service.ops.TestCertificate;
import docvault.service.period.PeriodContentV1;
import docvault.service.period.TestPeriods;
import docvault.service.vault.MethodKind;
import docvault.service.vault.TestMethods;
import docvault.service.vault.TestPersons;
import docvault.service.vault.UnlockMethodContentV1;
import docvault.service.vault.VaultContentV1;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-21: each field of the records is in the files of part 1, or somebody decided that it is not
 * (docs/spec/05, section 18.2). The test fills the fields by itself, so a new one is red without a
 * change here.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("FR-09")
class ExportFieldsTest extends PartWork {

    private static final String PLACES = "artyomsv/scrivener#471 exports the places on the pages";
    private static final String READING = "README.txt says that the state of the reading is not in";
    private static final String APP = "the app found or needs it, and no person typed it";

    /** What is in none of the files, and why. */
    private static final Map<String, String> LEFT_OUT =
            Stream.of(
                            Map.of(
                                    "document.packId", APP,
                                    "document.packVersion", APP,
                                    "document.namedByPerson", APP,
                                    "upload.mediaType", "the original shows it",
                                    "upload.trueBytes", "the original shows it",
                                    "upload.sha256", "SHA256SUMS has it for an original",
                                    "upload.objectId", "a name in S3 is in no file",
                                    "upload.jobIds", APP,
                                    "upload.statement", "artyomsv/scrivener#471, with the values"),
                            Map.of(
                                    "upload.readingState", READING,
                                    "upload.problem", READING,
                                    "upload.unreadablePages", READING,
                                    "upload.pageCount", "the original shows it",
                                    "upload.pages.page", "the original shows it",
                                    "upload.pages.textLayer", "the original shows it",
                                    "upload.pages.width", "the original shows it",
                                    "upload.pages.height", "the original shows it"),
                            places())
                    .flatMap(part -> part.entrySet().stream())
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

    private static Map<String, String> places() {
        return Stream.of("type", "year", "person", "issuer", "documentDate")
                .flatMap(name ->
                        Stream.of(
                                "document." + name + ".place",
                                "document." + name + ".differs.place"))
                .collect(Collectors.toMap(name -> name, _ -> PLACES));
    }

    /** What only a program needs, or what stands there in words. */
    private static final Set<String> NOT_IN_THE_TABLE = Set.of("vault.persons.role", "year.packId");

    /** The columns with closed bytes whose records the other test fills. */
    private static final Set<String> FILLED =
            Set.of(
                    "vault.locked_content",
                    "period.locked_content",
                    "unlock_method.locked_content",
                    "upload.locked_content",
                    "document.locked_content");

    /** The other ones, and why the export does not have them. */
    private static final Map<String, String> NOT_FILLED =
            Map.of(
                    "filing.locked_content", "artyomsv/scrivener#634 exports the returns",
                    "frozen_filing.locked_content", "artyomsv/scrivener#634 exports the returns",
                    "value_set.locked_content", "artyomsv/scrivener#471 exports the values",
                    "index_snapshot.locked_content", "the app makes it from the documents");

    /** Keys and check values. No person typed them, and a key is in no file. */
    private static final Set<String> NO_CONTENT =
            Set.of(
                    "vault.method_list_check",
                    "unlock_method.public_key",
                    "unlock_method.sealed_vault_key",
                    "data_key.locked_key",
                    "old_vault_key.locked_key",
                    "idempotency_key.key_hash",
                    "idempotency_key.body_check");

    /** By the type and not by the name, which a new table can choose. */
    private static final String CLOSED_COLUMNS =
            """
            SELECT c.relname || '.' || a.attname AS name
              FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid
             WHERE c.relnamespace = 'vault'::regnamespace AND c.relkind IN ('r', 'p')
               AND a.attnum > 0 AND NOT a.attisdropped AND a.atttypid = 'bytea'::regtype
            """;

    private final Map<String, String> household = new TreeMap<>();
    private final Map<String, String> papers = new TreeMap<>();

    private <T> T filled(
            Map<String, String> values, Class<T> type, String name, Map<String, Object> given) {
        FilledRecord<T> record = FilledRecord.of(type, name, given);
        values.putAll(record.values());
        return record.content();
    }

    /**
     * One record of each kind, with a value in each field. The document is for the person of the
     * vault, so its name is known, and only an own field can have the ID.
     */
    private void fillTheVault() {
        VaultContentV1 vault = filled(household, VaultContentV1.class, "vault", Map.of());
        PeriodContentV1 year = filled(household, PeriodContentV1.class, "year", Map.of());
        UnlockMethodContentV1 key = filled(household, UnlockMethodContentV1.class, "key", Map.of());
        UploadContentV1 upload = filled(papers, UploadContentV1.class, "upload", Map.of());
        users.asUser(
                sub,
                tx -> {
                    TestPersons.write(tx, vault);
                    TestPeriods.addYear(tx, year);
                    TestMethods.name(tx, MethodKind.RECOVERY_KEY, key);
                    UUID id = ExportedRows.addUpload(tx, upload);
                    UUID person = vault.persons().getFirst().personId();
                    Map<String, Object> given =
                            Map.of(
                                    "document.uploadId", id,
                                    "document.person.value", Optional.of(person),
                                    "document.person.differs.value", person);
                    papers.put("document.person.value", person.toString());
                    papers.put("document.person.differs.value", person.toString());
                    return ExportedRows.add(
                            tx, filled(papers, DocumentContentV1.class, "document", given));
                });
    }

    private static long count(String value, String text) {
        return Pattern.compile(
                        "(?<![\\w-])" + Pattern.quote(value) + "(?![\\w-])",
                        Pattern.CASE_INSENSITIVE)
                .matcher(text)
                .results()
                .count();
    }

    /**
     * The places whose value is not a whole word of the text. Some places have the same value, such
     * as a state or "true". The text needs it once for each of them that is not left out. Else all
     * of them are in the answer, because nobody knows which one is lost.
     */
    private static Set<String> missing(
            Map<String, String> values, Set<String> leftOut, String text) {
        Map<String, Set<String>> places = new TreeMap<>();
        values.forEach(
                (place, value) -> places.computeIfAbsent(value, _ -> new TreeSet<>()).add(place));
        Set<String> missing = new TreeSet<>();
        places.forEach((value, same) -> {
            long found = count(value, text);
            long wanted = same.stream().filter(place -> !leftOut.contains(place)).count();
            if (found < wanted) {
                missing.addAll(same);
            } else if (found == wanted) {
                same.stream().filter(leftOut::contains).forEach(missing::add);
            }
        });
        return missing;
    }

    @Test
    void eachFieldIsInTheExportOrSomebodyDecidedAboutIt() throws Exception {
        fillTheVault();

        TestZip zip = loaded(planned());

        assertEquals(Set.of(), missing(household, Set.of(), zip.text(VaultFile.PATH)));
        assertEquals(
                NOT_IN_THE_TABLE, missing(household, NOT_IN_THE_TABLE, zip.text(VaultTable.PATH)));
        String lists =
                Stream.of(DocumentsTable.PATH, VaultFile.PATH, ExportInfo.PATH)
                        .map(zip::text)
                        .collect(Collectors.joining("\n"));
        // Together, because the person of the document is also in the vault.
        Map<String, String> all = new TreeMap<>(household);
        all.putAll(papers);
        assertEquals(new TreeSet<>(LEFT_OUT.keySet()), missing(all, LEFT_OUT.keySet(), lists));
    }

    /** A new kind of record is red until it is filled above, or until somebody says why not. */
    @Test
    void eachKindOfRecordIsInTheExportOrSomebodyDecidedAboutIt() {
        List<String> columns =
                users.asUser(
                        sub,
                        tx -> tx.list(CLOSED_COLUMNS, Binder.NONE, row -> row.getString("name")));
        Set<String> known = new TreeSet<>(FILLED);
        known.addAll(NOT_FILLED.keySet());
        known.addAll(NO_CONTENT);
        assertEquals(known, new TreeSet<>(columns));
    }

    /** Else a field without a value would count as exported. */
    @Test
    void theTestFindsAFieldThatIsNotThere() {
        fillTheVault();
        assertEquals(household.keySet(), missing(household, Set.of(), "{}"));
        assertEquals(papers.keySet(), missing(papers, Set.of(), "{}"));
        assertEquals(
                List.of("key.keyNumber", "key.label"),
                household.keySet().stream().filter(name -> name.startsWith("key.")).toList());
    }

    /** Two new fields with "true", and the files have only one of them. */
    @Test
    void theTestFindsALostFieldWithTheValueOfAnotherOne() {
        Map<String, String> values = Map.of("a", "true", "b", "true", "c", "TEST-c");
        assertEquals(Set.of("a", "b"), missing(values, Set.of(), "true TEST-c"));
        assertEquals(Set.of(), missing(values, Set.of(), "true true TEST-c"));
        assertEquals(Set.of("b"), missing(values, Set.of("b"), "true TEST-c"));
        // Somebody exports a field that the list still leaves out.
        assertEquals(Set.of(), missing(values, Set.of("b"), "true true TEST-c"));
    }
}
