package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.service.db.TestDatabase.Role;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** Raw SQL in the shared database as one of the five roles. Each call has its own connection. */
public final class TestSql {

    /** The state of a missing right, and of a row that a policy refuses. */
    static final String REFUSED = "42501";

    private TestSql() {}

    static String actAs(String user) {
        return "SET docvault.sub = '" + user + "'; ";
    }

    public static void run(Role role, String sql) throws SQLException {
        try (Connection connection = TestDatabase.shared().connect(role);
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    /** The first value of the last statement. */
    static String ask(Role role, String sql) throws SQLException {
        try (Connection connection = TestDatabase.shared().connect(role);
                Statement statement = connection.createStatement()) {
            boolean rows = statement.execute(sql);
            while (!rows) {
                rows = statement.getMoreResults();
            }
            try (ResultSet result = statement.getResultSet()) {
                result.next();
                return result.getString(1);
            }
        }
    }

    /** All rows of one question, each value as text. */
    static List<List<String>> rows(Role role, String sql) throws SQLException {
        try (Connection connection = TestDatabase.shared().connect(role);
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            int width = result.getMetaData().getColumnCount();
            List<List<String>> rows = new ArrayList<>();
            while (result.next()) {
                List<String> row = new ArrayList<>();
                for (int column = 1; column <= width; column++) {
                    row.add(result.getString(column));
                }
                rows.add(row);
            }
            return rows;
        }
    }

    static void assertRefused(Role role, String sql) {
        SQLException error = assertThrows(SQLException.class, () -> run(role, sql), sql);
        assertEquals(REFUSED, error.getSQLState(), sql);
    }
}
