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

    /** The tables with locked content whose records the other test fills. */
    private static final Set<String> FILLED =
            Set.of("vault", "period", "unlock_method", "upload", "document");

    /** The other ones, and why the export does not have them. */
    private static final Map<String, String> NOT_FILLED =
            Map.of(
                    "filing", "artyomsv/scrivener#634 exports the returns",
                    "frozen_filing", "artyomsv/scrivener#634 exports the returns",
                    "value_set", "artyomsv/scrivener#471 exports the values",
                    "index_snapshot", "the app makes it from the documents");

    private static final String LOCKED_TABLES =
            """
            SELECT c.relname AS name
              FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid
             WHERE c.relnamespace = 'vault'::regnamespace AND c.relkind IN ('r', 'p')
               AND a.attname = 'locked_content'
            """;

    private final Map<String, String> household = new TreeMap<>();
    private final Map<String, String> papers = new TreeMap<>();

    private <T> T filled(
            Map<String, String> values, Class<T> type, String name, Map<String, Object> given) {
        FilledRecord<T> record = FilledRecord.of(type, name, given);
        values.putAll(record.values());
        return record.content();
    }

    /** One record of each kind, with a value in each field. */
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
                    Map<String, Object> given = Map.of("document.uploadId", id);
                    return ExportedRows.add(
                            tx, filled(papers, DocumentContentV1.class, "document", given));
                });
    }

    /** The places whose value is not a whole word of the text. */
    private static Set<String> missing(Map<String, String> values, String text) {
        return values.entrySet().stream()
                .filter(one ->
                        !Pattern.compile(
                                        "(?<![\\w-])"
                                                + Pattern.quote(one.getValue())
                                                + "(?![\\w-])",
                                        Pattern.CASE_INSENSITIVE)
                                .matcher(text)
                                .find())
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @Test
    void eachFieldIsInTheExportOrSomebodyDecidedAboutIt() throws Exception {
        fillTheVault();

        TestZip zip = loaded(planned());

        assertEquals(Set.of(), missing(household, zip.text(VaultFile.PATH)));
        assertEquals(NOT_IN_THE_TABLE, missing(household, zip.text(VaultTable.PATH)));
        String lists =
                Stream.of(DocumentsTable.PATH, VaultFile.PATH, ExportInfo.PATH)
                        .map(zip::text)
                        .collect(Collectors.joining("\n"));
        assertEquals(new TreeSet<>(LEFT_OUT.keySet()), missing(papers, lists));
    }

    /** A new kind of record is red until it is filled above, or until somebody says why not. */
    @Test
    void eachKindOfRecordIsInTheExportOrSomebodyDecidedAboutIt() {
        List<String> tables =
                users.asUser(
                        sub,
                        tx -> tx.list(LOCKED_TABLES, Binder.NONE, row -> row.getString("name")));
        Set<String> known = new TreeSet<>(FILLED);
        known.addAll(NOT_FILLED.keySet());
        assertEquals(known, new TreeSet<>(tables));
    }

    /** Else a field without a value would count as exported. */
    @Test
    void theTestFindsAFieldThatIsNotThere() {
        fillTheVault();
        assertEquals(household.keySet(), missing(household, "{}"));
        assertEquals(papers.keySet(), missing(papers, "{}"));
        assertEquals(
                List.of("key.keyNumber", "key.label"),
                household.keySet().stream().filter(name -> name.startsWith("key.")).toList());
    }
}
