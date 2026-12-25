package docvault.service.db;

import static docvault.service.db.TestSql.ask;
import static docvault.service.db.TestSql.assertRefused;
import static docvault.service.db.TestSql.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.db.Catalog.Column;
import docvault.service.db.TestDatabase.Role;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;

/**
 * The checks and rights of the corpus tables with raw SQL (docs/spec/02, sections 6.12 and 7.1). No
 * row stays: each statement is refused, or its transaction does not end.
 */
@Covers({"FR-50", "FR-51", "FR-52"})
class CorpusTablesTest {

    private static final List<String> TABLES =
            List.of(
                    "corpus.corpus_event",
                    "corpus.corpus_release",
                    "corpus.source",
                    "corpus.source_version");

    private static final String SOURCE = "00000000-0000-4000-8000-0000000000c0";
    private static final String OTHER_SOURCE = "00000000-0000-4000-8000-0000000000c1";

    private static final String SOURCES =
            """
            BEGIN;
            INSERT INTO corpus.source (id, publisher, title, url, jurisdiction)
            SELECT id, 'TEST-publisher', 'TEST-title', 'https://test.invalid/a', 'CH-ZH'
              FROM unnest('{%s, %s}'::uuid[]) AS id;
            """
                    .formatted(SOURCE, OTHER_SOURCE);

    /** A version with all fields. Its texts are the source, the number, the state and the year. */
    private static final String VERSION =
            """
            INSERT INTO corpus.source_version (id, source_id, number, state, valid_from_year,
                   downloaded_on, media_type, file_bytes, file_sha256, text_sha256, page_count,
                   file_object, text_object, signature, approved_at)
            VALUES (gen_random_uuid(), '%s', %d, '%s', %d, '1970-01-01', 'application/pdf', 1,
                    sha256('TEST-file'), sha256('TEST-text'), 1, gen_random_uuid(),
                    gen_random_uuid(), decode(repeat('00', 64), 'hex'), now());
            """;

    private static final String RELEASE =
            """
            BEGIN;
            INSERT INTO corpus.corpus_release (id, number, version_ids, bundle_object,
                   bundle_sha256, signature)
            VALUES (gen_random_uuid(), 1000000, '{}', gen_random_uuid(),
                    decode(repeat('00', %d), 'hex'), decode(repeat('00', %d), 'hex'));
            """;

    private static final String COUNT = "SELECT count(*) FROM corpus.source_version";

    @BeforeAll
    static void migrate() {
        MigratedDatabase.prepare();
    }

    @Test
    void aSecondApprovedVersionForTheSameSourceAndYearIsRefused() throws SQLException {
        String first = SOURCES + version(SOURCE, 1, "APPROVED", 1970);

        assertFault("source_version_one_approved_uq", first + version(SOURCE, 2, "APPROVED", 1970));

        for (String second :
                List.of(
                        version(SOURCE, 2, "APPROVED", 1971),
                        version(SOURCE, 2, "REPLACED", 1970),
                        version(SOURCE, 2, "DRAFT", 1970),
                        version(OTHER_SOURCE, 1, "APPROVED", 1970))) {
            assertEquals("2", ask(Role.APP, first + second + COUNT), second);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "media_type",
                "file_bytes",
                "file_sha256",
                "text_sha256",
                "page_count",
                "file_object",
                "text_object",
                "signature",
                "approved_at"
            })
    void anApprovedVersionWithoutAFieldIsRefused(String column) throws SQLException {
        String remove = "UPDATE corpus.source_version SET " + column + " = NULL; ";

        for (String state : List.of("APPROVED", "REPLACED")) {
            assertFault(
                    "source_version_ready_ck", SOURCES + version(SOURCE, 1, state, 1970) + remove);
        }
        for (String state : List.of("DRAFT", "WITHDRAWN")) {
            String change = SOURCES + version(SOURCE, 1, state, 1970) + remove;
            assertEquals("1", ask(Role.APP, change + COUNT), state);
        }
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "source_version_state_ck      | state = 'TEST'",
                "source_version_years_ck      | valid_to_year = 1969",
                "source_version_dates_ck      | valid_from = '1970-01-02', valid_to = '1970-01-01'",
                "source_version_hash_ck       | file_sha256 = '\\x00'",
                "source_version_hash_ck       | text_sha256 = '\\x00'",
                "source_version_hash_ck       | file_sha256 = NULL, text_sha256 = '\\x00'",
                "source_version_signature_ck  | signature = ''"
            })
    void aWrongValueOfAVersionIsRefused(String constraint, String change) {
        assertFault(
                constraint,
                SOURCES
                        + version(SOURCE, 1, "DRAFT", 1970)
                        + "UPDATE corpus.source_version SET "
                        + change);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "source_texts_ck        | publisher = ''",
                "source_texts_ck        | title = repeat('a', 401)",
                "source_url_ck          | url = 'http://test.invalid/a'",
                "source_url_ck          | url = concat('https://', repeat('a', 1000))",
                "source_jurisdiction_ck | jurisdiction = 'ch'",
                "source_jurisdiction_ck | jurisdiction = 'CH-'",
                "source_version_no_ck   | version = 0"
            })
    void aWrongValueOfASourceIsRefused(String constraint, String change) {
        assertFault(constraint, SOURCES + "UPDATE corpus.source SET " + change);
    }

    @Test
    void aWrongReleaseOrEventIsRefused() throws SQLException {
        String good = RELEASE.formatted(32, 64);
        String count = "SELECT count(*) FROM corpus.corpus_release WHERE number = 1000000";

        assertEquals("1", ask(Role.APP, good + count));
        assertFault("corpus_release_number_uq", good + good.replace("BEGIN;", ""));
        assertFault("corpus_release_hash_ck", RELEASE.formatted(31, 64));
        assertFault("corpus_release_signature_ck", RELEASE.formatted(32, 0));
        assertFault("corpus_event_action_ck", SOURCES + event("TEST"));
    }

    @Test
    void theSameNumberTwiceIsRefused() {
        assertFault(
                "source_version_number_uq",
                SOURCES + version(SOURCE, 1, "DRAFT", 1970) + version(SOURCE, 1, "DRAFT", 1971));
    }

    @Test
    void theAppHasOnlyTheNamedRights() throws SQLException {
        String rights =
                """
                SELECT string_agg(right_name, ' ' ORDER BY right_name)
                  FROM unnest('{DELETE,INSERT,REFERENCES,SELECT,TRIGGER,TRUNCATE,UPDATE}'::text[])
                       AS right_name
                 WHERE has_table_privilege('%s', right_name)
                """;

        assertEquals(
                List.of(
                        "INSERT SELECT",
                        "INSERT SELECT",
                        "INSERT SELECT UPDATE",
                        "INSERT SELECT UPDATE"),
                List.of(
                        ask(Role.APP, rights.formatted(TABLES.get(0))),
                        ask(Role.APP, rights.formatted(TABLES.get(1))),
                        ask(Role.APP, rights.formatted(TABLES.get(2))),
                        ask(Role.APP, rights.formatted(TABLES.get(3)))));
    }

    @ParameterizedTest
    @EnumSource(
            value = Role.class,
            names = {"WORKER", "LOGCLEAN"})
    void otherRolesHaveNoRight(Role role) {
        for (String table : TABLES) {
            assertRefused(role, "SELECT count(*) FROM " + table);
        }
    }

    /** So no corpus table says which vault or user has something to do with a source. */
    @Test
    void onlyTheEventNamesAPersonAndNoTableNamesAVault() throws SQLException {
        List<Column> columns =
                Catalog.columns().stream()
                        .filter(column -> column.table().startsWith("corpus."))
                        .toList();

        assertEquals(TABLES, columns.stream().map(Column::table).distinct().sorted().toList());
        assertEquals(List.of("corpus.corpus_event.editor_sub"), names(columns.stream()));
        assertEquals(
                List.of("corpus.test.vault_id", "corpus.test.owner_sub", "corpus.test.log_user_id"),
                names(
                        Stream.of("vault_id", "owner_sub", "log_user_id", "url")
                                .map(name -> new Column("corpus.test", name, "text"))));
    }

    private static List<String> names(Stream<Column> columns) {
        return columns.filter(column ->
                        column.name().matches(".*(?:vault|user|owner|person).*|(?:.*_)?sub"))
                .map(column -> column.table() + "." + column.name())
                .toList();
    }

    private static String version(String source, int number, String state, int year) {
        return VERSION.formatted(source, number, state, year);
    }

    private static String event(String action) {
        return "INSERT INTO corpus.corpus_event (editor_sub, action, source_id)"
                + " VALUES ('TEST-editor', '%s', '%s')".formatted(action, SOURCE);
    }

    private static void assertFault(String constraint, String sql) {
        PSQLException error = assertThrows(PSQLException.class, () -> run(Role.APP, sql), sql);
        assertEquals(constraint, error.getServerErrorMessage().getConstraint(), sql);
    }
}
