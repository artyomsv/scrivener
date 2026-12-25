package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.JavaFile.Part;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-14: tables, states, job types, failure codes, error codes and access log actions in code
 * are names of the README, and so are the minimum states of its section 8. A name of the README
 * that no code uses yet is no fault. SQL is read for tables and states only: the database checks
 * only the form of a code and of an action.
 */
class ReadmeNamesTest extends ArchitectureTest {

    private static final Pattern PRODUCT =
            Pattern.compile("(?!(?:arch|fake-ai)/)[^/]+/src/main/.+\\.(?:java|sql)");

    private static final Pattern NEW_TABLE =
            Pattern.compile(
                    "(?i)\\bCREATE\\s+(?:UNLOGGED\\s+)?TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?"
                            + "([\\w.\"]+)");

    /** The columns whose words are in README, sections 9 and 10. */
    private static final String COLUMN = "\\b(?:state|kind|purpose|step|type|target_type|reason)";

    private static final Pattern WORDS_IN_SQL =
            Pattern.compile(
                    COLUMN
                            + "\\s*(?:(?:NOT\\s+)?IN\\s*\\(([^)]*)\\)|(?:=|<>)\\s*('[^']*')"
                            + "|TEXT\\b[^,;]*?\\bDEFAULT\\s+('[^']*'))");

    private static final Pattern WORD = Pattern.compile("'([A-Z][A-Z0-9_]*)'");

    private static final Pattern CONSTANT = Pattern.compile("(?:@[\\w.]+\\s*)*([A-Z][A-Z0-9_]*)");

    /** The two ways to refuse a request: domain code, and the answers of the gateway. */
    private static final Pattern REFUSAL =
            Pattern.compile("(?:\\bnew\\s+Refusal|\\bproblem)\\s*\\([^;\"{]*\"([^\"]*)\"");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-14",
                ReadmeNamesTest::check,
                List.of(
                        sql("CREATE TABLE vault.test_table (id INT);"),
                        sql("CREATE UNLOGGED TABLE test_table (id INT);"),
                        sql("CHECK (state IN ('SETUP', 'TEST_STATE'))"),
                        sql("CHECK (state IN ('SETUP',\n    'WRITING'))"),
                        sql("state TEXT NOT NULL DEFAULT 'TEST_STATE'"),
                        sql("SELECT 0 WHERE kind <> 'TEST_KIND';"),
                        java("enum VaultState { SETUP, TEST_STATE }"),
                        java("enum State { A, TEST_STATE }"),
                        java("enum JobState { QUEUED, TEST_STATE; }"),
                        java("enum JobType { SCAN, TEST_TYPE }"),
                        java("enum FailureCode { VIRUS_FOUND(0), TEST_CODE(1); }"),
                        java("enum NormalEnd { OK, TEST_END }"),
                        java("enum ErrorCode { NOT_FOUND, TEST_CODE }"),
                        java("enum AccessAction { LOGIN, TEST_ACTION }"),
                        java("class A { void a() { throw new Refusal(\"test_code\"); } }"),
                        java("class A { void a() { problem(exchange, 404, \"test_code\"); } }")),
                List.of());
    }

    private static PlantedFault sql(String text) {
        return new PlantedFault("TEST-module/src/main/resources/db/migration/V0__TEST.sql", text);
    }

    private static PlantedFault java(String text) {
        return new PlantedFault("TEST-module/src/main/java/docvault/test/A.java", text);
    }

    @Test
    void namesOfTheReadmeAreNoFault() {
        assertEquals(
                List.of(),
                in(
                        sql(
                                """
                                -- CREATE TABLE test.comment (state TEXT DEFAULT 'TEST_STATE');
                                CREATE UNLOGGED TABLE session.unlock_check (
                                  state     TEXT NOT NULL DEFAULT 'STARTED',
                                  language  TEXT NOT NULL DEFAULT 'en',
                                  CHECK (state IN ('STARTED', 'PASSED', 'USED',
                                                   'FAILED', 'EXPIRED')),
                                  CHECK (language IN ('de', 'en')),
                                  CHECK (type NOT IN ('SCAN', 'OCR'))
                                );
                                """)));
        assertEquals(
                List.of(),
                in(
                        java(
                                """
                                enum DeletionTaskState { PLANNED, @Deprecated RUNNING, DONE }
                                enum FailureCode {
                                    VIRUS_FOUND(Reaction.STOP),
                                    OCR_FAILED(Reaction.TRY_AGAIN) { int a() { return A; } };
                                    private static final int OTHER = 0;
                                }
                                enum Colour { TEST_RED }
                                class A {
                                    // new Refusal("test_code")
                                    void a() { throw new Refusal("vault_locked"); }
                                    void problem(int status, String code) { b = "{TEST}"; }
                                }
                                """)));
    }

    @Test
    void aFindingNamesOnlyTheUnknownWord() {
        assertEquals(
                List.of(
                        "TEST_STATE is no word of README, sections 9 and 10",
                        "TEST_CODE is not in the README list for ErrorCode"),
                in(
                        java(
                                """
                                enum UploadState { STORED, TEST_STATE, READ }
                                enum ErrorCode { NOT_FOUND, TEST_CODE }
                                """)));
    }

    private static List<String> in(PlantedFault file) {
        Repository repository =
                Repository.empty()
                        .with(NameLists.README, Repository.ofThisBuild().text(NameLists.README))
                        .with(file.path(), file.text());
        return check(repository).stream().map(Finding::text).toList();
    }

    private static List<Finding> check(Repository repository) {
        NameLists lists = NameLists.read(repository);
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            if (PRODUCT.matcher(path).matches()) {
                findings.addAll(
                        path.endsWith(".sql")
                                ? inSql(path, repository.code(path), lists)
                                : inJava(path, repository, lists));
            }
        }
        return findings;
    }

    private static List<Finding> inSql(String path, String code, NameLists lists) {
        List<Finding> findings = new ArrayList<>();
        Matcher table = NEW_TABLE.matcher(code);
        while (table.find()) {
            String name = table.group(1).replace("\"", "");
            if (!lists.tables().contains(name)) {
                String text = name + " is no table of README, section 7";
                findings.add(Finding.at(path, code, table.start(), text));
            }
        }
        Matcher part = WORDS_IN_SQL.matcher(code);
        while (part.find()) {
            Set<String> words = new LinkedHashSet<>();
            WORD.matcher(part.group()).results().forEach(word -> words.add(word.group(1)));
            for (String word : lists.unknown(words)) {
                findings.add(Finding.at(path, code, part.start(), noWord(word)));
            }
        }
        return findings;
    }

    private static List<Finding> inJava(String path, Repository repository, NameLists lists) {
        List<Finding> findings = new ArrayList<>();
        JavaFile file = JavaFile.read(repository.text(path));
        for (Part type : file.types()) {
            String name = type.head().name();
            if (!type.head().word().equals("enum")) {
                continue;
            }
            Set<String> constants = constants(file.body(type));
            Set<String> permitted = lists.enums().get(name);
            if (permitted != null) {
                constants.removeAll(permitted);
                for (String word : constants) {
                    String text = word + " is not in the README list for " + name;
                    findings.add(new Finding(path, file.firstLine(type), text));
                }
            } else if (name.endsWith("State")) {
                for (String word : lists.unknown(constants)) {
                    findings.add(new Finding(path, file.firstLine(type), noWord(word)));
                }
            }
        }
        String code = repository.code(path);
        Matcher refusal = REFUSAL.matcher(code);
        while (refusal.find()) {
            String word = refusal.group(1);
            Set<String> errors = lists.enums().get(NameLists.ERROR_CODE);
            if (!errors.contains(word.toUpperCase(Locale.ROOT))) {
                String text = word + " is no error code of README, section 11";
                findings.add(Finding.at(path, code, refusal.start(), text));
            }
        }
        return findings;
    }

    private static String noWord(String word) {
        return word + " is no word of README, sections 9 and 10";
    }

    /** The names before the first ";", without what stands in brackets. */
    private static Set<String> constants(String body) {
        String before = "";
        String flat = body.substring(1);
        while (!flat.equals(before)) {
            before = flat;
            flat = flat.replaceAll("[({][^(){}]*[)}]", " ");
        }
        Set<String> names = new LinkedHashSet<>();
        for (String part : flat.split(";", -1)[0].split(",", -1)) {
            Matcher name = CONSTANT.matcher(part.strip());
            if (name.lookingAt()) {
                names.add(name.group(1));
            }
        }
        return names;
    }
}
