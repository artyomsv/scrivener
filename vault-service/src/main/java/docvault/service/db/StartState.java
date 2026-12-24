package docvault.service.db;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

/** Reads what the start checks 3 to 5 compare (docs/spec/09, section 13). It decides nothing. */
@Singleton
public class StartState {

    /** The number of the newest file in db/migration. A new file changes it. */
    public static final String SCHEMA_OF_THIS_BUILD = "3";

    /** "used" is the role itself and each role that it can become with SET ROLE. */
    private static final String ROLES =
            """
            SELECT login.rolname,
                   bool_or(used.rolsuper),
                   bool_or(used.rolbypassrls),
                   bool_or(used.rolname = 'docvault_migrate'),
                   bool_or(EXISTS (SELECT 1 FROM pg_catalog.pg_class c
                                    WHERE c.relowner = used.oid AND c.relkind IN ('r', 'p')))
              FROM pg_catalog.pg_roles login
              JOIN pg_catalog.pg_roles used ON pg_has_role(login.oid, used.oid, 'MEMBER')
             WHERE login.rolname IN ('docvault_app', 'docvault_worker')
             GROUP BY login.rolname
            """;

    /** In these schemas each table has the access V or U (docs/spec/README, section 7). */
    private static final String TABLES =
            """
            SELECT c.relrowsecurity, c.relforcerowsecurity
              FROM pg_catalog.pg_class c
              JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
             WHERE n.nspname IN ('vault', 'session', 'audit') AND c.relkind IN ('r', 'p')
            """;

    private static final String VERSION =
            """
            SELECT version FROM ops.flyway_schema_history
             WHERE success AND version IS NOT NULL
             ORDER BY installed_rank DESC LIMIT 1
            """;

    /** The SQLSTATE class of a missing table and of a missing right. */
    private static final String NOT_THERE = "42";

    private final Pools pools;

    @Inject
    StartState(Pools pools) {
        this.pools = pools;
    }

    private interface Row<T> {
        T read(ResultSet row) throws SQLException;
    }

    public List<RoleRights> roles() {
        try {
            return ask(
                    pools.app(),
                    ROLES,
                    row ->
                            new RoleRights(
                                    row.getString(1),
                                    row.getBoolean(2),
                                    row.getBoolean(3),
                                    row.getBoolean(4),
                                    row.getBoolean(5)));
        } catch (SQLException e) {
            throw new DatabaseRefusedException(e);
        }
    }

    public List<RowSecurity> tables() {
        try {
            return ask(
                    pools.app(),
                    TABLES,
                    row -> new RowSecurity(row.getBoolean(1), row.getBoolean(2)));
        } catch (SQLException e) {
            throw new DatabaseRefusedException(e);
        }
    }

    /** Empty when the command "migrate" never ran on this database. */
    public Optional<String> schemaVersion() {
        try {
            return ask(pools.worker(), VERSION, row -> row.getString(1)).stream().findFirst();
        } catch (SQLException e) {
            if (e.getSQLState() != null && e.getSQLState().startsWith(NOT_THERE)) {
                return Optional.empty();
            }
            throw new DatabaseRefusedException(e);
        }
    }

    private static <T> List<T> ask(DataSource pool, String sql, Row<T> row) throws SQLException {
        try (Connection connection = pool.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet result = statement.executeQuery()) {
            List<T> rows = new ArrayList<>();
            while (result.next()) {
                rows.add(row.read(result));
            }
            return rows;
        }
    }
}
