package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.service.log.LogLines;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;

import io.vertx.core.json.JsonObject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The table of part 02, section 4, and what a fault of the database leaves in the log. */
class SqlFaultsTest {

    private static final Set<String> FIXED = Set.of("ts", "level", "service", "version", "event");

    private static final String ADD =
            "INSERT INTO vault.app_user (sub, log_user_id, language) VALUES (?, ?, ?)";

    @ParameterizedTest
    @CsvSource({
        "DV001, KEY_CHANGE_RUNNING",
        "40001, SERVICE_UNAVAILABLE",
        "40P01, SERVICE_UNAVAILABLE",
        "57014, SERVICE_UNAVAILABLE",
        "55P03, SERVICE_UNAVAILABLE",
        "53300, SERVICE_UNAVAILABLE",
        "57P01, SERVICE_UNAVAILABLE",
        "57P02, SERVICE_UNAVAILABLE",
        "57P03, SERVICE_UNAVAILABLE",
        "08000, SERVICE_UNAVAILABLE",
        "08006, SERVICE_UNAVAILABLE"
    })
    void aKnownStateHasItsCodeAndNoLine(String state, ErrorCode code) {
        SQLException fault = new SQLException("CANARY-message", state);

        assertEquals(
                List.of(),
                LogLines.of(() -> assertEquals(code, SqlFaults.toRefusal(fault).code())));
    }

    @Test
    void onlyTheIndexOfNewMethodsMakesAStateConflict() {
        assertEquals(
                List.of(),
                LogLines.of(() ->
                        assertCode(
                                ErrorCode.STATE_CONFLICT, notUnique("unlock_method_one_new_uq"))));

        JsonObject line =
                onlyLine(() -> assertCode(ErrorCode.INTERNAL_ERROR, notUnique("test_uq")));

        assertEquals("23505", line.getString("sqlState"));
        assertEquals("test_uq", line.getString("constraint"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CANARY-state", "40001; CANARY", ""})
    void aTextOfAnotherFormIsNotWritten(String text) {
        JsonObject line =
                onlyLine(() -> SqlFaults.toRefusal(new SQLException("CANARY-message", text)));

        assertEquals(FIXED, line.fieldNames());
    }

    @Test
    void aFaultWithoutAStateIsAFaultOfOurs() {
        JsonObject line =
                onlyLine(() ->
                        assertCode(ErrorCode.INTERNAL_ERROR, new SQLException("CANARY-message")));

        assertEquals(FIXED, line.fieldNames());
    }

    /** The server refuses the value and names it in its message. */
    @Test
    void theLogHasOnlyTheStateAndTheConstraint() {
        try (OneConnection connection = new OneConnection()) {
            JsonObject one = onlyLine(() -> add(connection, List.of("CANARY-de")));
            JsonObject batch = onlyLine(() -> add(connection, List.of("en", "CANARY-de")));

            for (JsonObject line : List.of(one, batch)) {
                assertFalse(line.encode().contains("CANARY"), line::encode);
                assertEquals("database_fault", line.getString("event"));
                assertEquals("ERROR", line.getString("level"));
                assertEquals("23514", line.getString("sqlState"));
                assertEquals("app_user_language_ck", line.getString("constraint"));
                assertEquals(FIXED.size() + 2, line.size(), line::encode);
            }
        }
    }

    /** One language makes one statement, more make a batch. */
    private static void add(OneConnection connection, List<String> languages) {
        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () ->
                                connection.asUser(
                                        "TEST-fault",
                                        tx ->
                                                languages.size() == 1
                                                        ? tx.update(
                                                                ADD,
                                                                statement ->
                                                                        bind(
                                                                                statement,
                                                                                languages
                                                                                        .getFirst()))
                                                        : tx.batch(
                                                                ADD,
                                                                languages,
                                                                SqlFaultsTest::bind)));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
    }

    private static void bind(PreparedStatement statement, String language) throws SQLException {
        statement.setString(1, "TEST-fault");
        statement.setObject(2, UUID.randomUUID());
        statement.setString(3, language);
    }

    private static SQLException notUnique(String constraint) {
        String end = "\0";
        return new PSQLException(
                new ServerErrorMessage(
                        String.join(end, "SERROR", "C23505", "MCANARY-message", "n" + constraint)
                                + end),
                false);
    }

    private static void assertCode(ErrorCode code, SQLException fault) {
        assertEquals(code, SqlFaults.toRefusal(fault).code());
    }

    private static JsonObject onlyLine(Runnable action) {
        List<JsonObject> lines = LogLines.of(action);
        assertEquals(1, lines.size(), lines::toString);
        return lines.getFirst();
    }
}
