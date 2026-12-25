package docvault.service.db;

import docvault.service.db.TestDatabase.Role;
import docvault.service.db.WallRows.User;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Raw SQL as docvault_app on the rows of another user, without the filter of a DAO. Nothing of it
 * stays in the database.
 */
final class WallAttack {

    /**
     * Who asks.
     *
     * @param setting the statement before the attack. Empty for a connection that never had a user
     * @param ownRows how many rows of each table belong to the one who asks
     */
    private record Actor(String name, String setting, String ownRows) {}

    private final User victim;
    private final User attacker;
    private final List<Actor> actors;
    private final List<String> faults = new ArrayList<>();

    private WallAttack(User victim, User attacker) {
        this.victim = victim;
        this.attacker = attacker;
        this.actors =
                List.of(
                        new Actor("B", TestSql.actAs(attacker.sub()), "1"),
                        new Actor("an empty user", TestSql.actAs(""), "0"),
                        new Actor("nobody", "", "0"));
    }

    /**
     * Each attack that reached a row. Both users have the rows of {@link WallRows#INSERTS}.
     *
     * @param inserts the row of each table that the victim has
     */
    static List<String> faults(Map<String, String> inserts, User victim, User attacker)
            throws SQLException {
        WallAttack attack = new WallAttack(victim, attacker);
        for (Map.Entry<String, List<String>> table : WallRows.columns().entrySet()) {
            String insert = inserts.get(table.getKey());
            String key = WallRows.keyColumn(table.getValue());
            if (insert == null) {
                attack.faults.add(table.getKey() + " has no row in WallRows");
            } else if (key.isEmpty()) {
                attack.faults.add(table.getKey() + " has no column of its owner");
            } else {
                attack.readAndChange(table.getKey(), key);
                attack.insert(table.getKey(), table.getValue(), insert);
            }
        }
        return attack.faults;
    }

    private void readAndChange(String table, String key) throws SQLException {
        String own = attacker.key(key);
        for (Actor actor : actors) {
            String select = "SELECT count(*) FROM (SELECT * FROM %s) AS found".formatted(table);
            expect(table, "SELECT", actor, select, List.of(actor.ownRows()));

            // Without WHERE and RETURNING, so only the policy for UPDATE decides.
            String update = "UPDATE %s SET %s = '%s'".formatted(table, key, own);
            expect(table, "UPDATE", actor, update, List.of(actor.ownRows(), TestSql.REFUSED));

            String others =
                    actor.ownRows().equals("0") ? "" : " WHERE %s <> '%s'".formatted(key, own);
            String delete = "DELETE FROM " + table + others;
            expect(table, "DELETE", actor, delete, List.of("0", TestSql.REFUSED));
        }
    }

    /** The policy decides before the primary key, so any other error means: the row was let in. */
    private void insert(String table, List<String> columns, String insert) throws SQLException {
        for (Actor actor : actors) {
            expect(table, "INSERT", actor, victim.fill(insert), List.of(TestSql.REFUSED));
        }
        if (columns.contains("sub") && columns.contains("vault_id")) {
            User mixed = new User(attacker.sub(), victim.vault(), UUID.randomUUID());
            String statement = mixed.fill(insert);
            expect(
                    table,
                    "INSERT with the vault of A",
                    actors.getFirst(),
                    statement,
                    List.of(TestSql.REFUSED));
        }
    }

    private void expect(String table, String what, Actor actor, String sql, List<String> good)
            throws SQLException {
        String result = result(actor, sql);
        if (!good.contains(result)) {
            faults.add("%s: %s as %s gives %s".formatted(table, what, actor.name(), result));
        }
    }

    /** The number of rows, or the state of the error. */
    private static String result(Actor actor, String sql) throws SQLException {
        try (Connection connection = TestDatabase.shared().connect(Role.APP);
                Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            if (!actor.setting().isEmpty()) {
                statement.execute(actor.setting());
            }
            String result = execute(statement, sql);
            connection.rollback();
            return result;
        }
    }

    private static String execute(Statement statement, String sql) {
        try {
            // nosemgrep: java.lang.security.audit.sqli.jdbc-sqli.jdbc-sqli names from the catalog
            if (!statement.execute(sql)) {
                return String.valueOf(statement.getUpdateCount());
            }
            try (ResultSet rows = statement.getResultSet()) {
                rows.next();
                return rows.getString(1);
            }
        } catch (SQLException e) {
            return e.getSQLState();
        }
    }
}
