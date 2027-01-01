package docvault.service.db;

import docvault.service.db.TestDatabase.Role;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One row of a user in each table, for a test that deletes all of them. The rows come from {@link
 * WallRows}, so a new table is in the test as soon as it has a row there.
 */
public final class UserRows {

    /** Each name of a column that says whose row it is. */
    private static final Pattern OWNER = Pattern.compile("(?:.+_)?sub|vault_id|log_user_id");

    /** The log of the changes of the corpus. It names an editor and stays (docs/spec/02, 14.2). */
    private static final String PERMITTED = "corpus.corpus_event";

    /**
     * Each table that has one of these three values in any column of any row. It is asked without
     * row-level security: when the vault is gone, a row that it left is hidden from its user.
     */
    private static final String TABLES_WITH =
            """
            SELECT n.nspname || '.' || c.relname
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r', 'p')
               AND n.nspname !~ '^(pg_|information_schema$|test_)'
               AND strpos(query_to_xml(format('SELECT 1 FROM %I.%I AS r'
                                                || ' WHERE (r.*)::text ~ %L LIMIT 1',
                                              n.nspname, c.relname, '{sub}|{vault}|{id}'),
                                       false, false, '')::text, '<row>') > 0
             ORDER BY 1
            """;

    private final WallRows.User user;

    private UserRows(WallRows.User user) {
        this.user = user;
    }

    /** For a user who has a vault and no other row yet. */
    public static UserRows add(OneConnection connection, String sub) throws SQLException {
        UUID vault = one(connection, sub, "SELECT id FROM vault.vault");
        UUID log = one(connection, sub, "SELECT log_user_id FROM vault.app_user");
        WallRows.User user = new WallRows.User(sub, vault, log);
        for (Map.Entry<String, String> insert : WallRows.INSERTS.entrySet()) {
            if (!Set.of("vault.app_user", "vault.vault").contains(insert.getKey())) {
                TestSql.run(Role.APP, TestSql.actAs(sub) + user.fill(insert.getValue()));
            }
        }
        return new UserRows(user);
    }

    private static UUID one(OneConnection connection, String sub, String sql) {
        return connection.asUser(
                sub,
                tx -> tx.one(sql, Binder.NONE, row -> row.getObject(1, UUID.class)).orElseThrow());
    }

    /** The upload, and also the owner of the file. The file is still written. */
    public UUID upload() {
        return user.id();
    }

    /** Also when the rows are gone already. */
    public void remove() throws IOException, InterruptedException, SQLException {
        WallRows.remove(user);
    }

    /**
     * Each table whose rows name a user or a vault, or that points to one with a foreign key. From
     * the catalog of the database.
     */
    public static Set<String> tables() throws SQLException {
        Set<String> tables = new TreeSet<>(Catalog.tablesBelowAUser());
        for (Catalog.Column column : Catalog.columns()) {
            if (OWNER.matcher(column.name()).matches() && !PERMITTED.equals(column.table())) {
                tables.add(column.table());
            }
        }
        return tables;
    }

    /** Each table that has a row of this user now, also when the vault is gone. */
    public Set<String> tablesNow() throws IOException, InterruptedException {
        return tablesIn(user.fill(TABLES_WITH));
    }

    /** Each table with a row that holds this ID, whoever owns the row. */
    public static Set<String> tablesWith(String id) throws IOException, InterruptedException {
        return tablesIn(TABLES_WITH.replace("{sub}|{vault}|{id}", id));
    }

    private static Set<String> tablesIn(String question) throws IOException, InterruptedException {
        String found = TestDatabase.shared().asSuperuser(question);
        return new TreeSet<>(found.lines().filter(line -> !line.isBlank()).toList());
    }
}
