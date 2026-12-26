package docvault.service.db;

import java.util.ArrayList;
import java.util.List;

/** PLANTED, only for a trial in CI. */
public final class Planted {

    /** For each table: its name, a digest of the rows as they come, and one of the sorted rows. */
    private static final String ORDERS =
            """
            SELECT c.relname || ' ' || md5(query_to_xml(format('SELECT * FROM %I.%I',
                       n.nspname, c.relname), true, false, '')::text)
                   || ' ' || md5(query_to_xml(format('SELECT * FROM %I.%I AS r ORDER BY (r.*)::text',
                       n.nspname, c.relname), true, false, '')::text)
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r', 'p')
               AND c.relrowsecurity
               AND has_table_privilege(c.oid, 'SELECT')
             ORDER BY c.oid
            """;

    private Planted() {}

    /** Changes no row. PostgreSQL does the same alone, about once a minute. */
    public static String analyze(OneConnection connection, String a, String b) {
        List<String> before = orders(connection, a, b);
        String plan = plan(connection, a);
        superuser("ANALYZE");
        List<String> after = orders(connection, a, b);
        List<String> moved = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (int place = 0; place < before.size(); place++) {
            String[] old = before.get(place).split(" ", -1);
            String[] now = after.get(place).split(" ", -1);
            String table = (place < before.size() / 2 ? "A " : "B ") + old[0];
            if (!old[1].equals(now[1])) {
                moved.add(table);
            }
            if (!old[2].equals(now[2])) {
                changed.add(table);
            }
        }
        return "ANALYZE: other order in "
                + moved
                + ", other content in "
                + changed
                + ", plans of A before "
                + plan
                + " and after "
                + plan(connection, a);
    }

    /** Writes a row of this user, a short time after an answer. */
    public static void changeLate(String sub) {
        Thread.ofVirtual()
                .start(() -> {
                    java.util.concurrent.locks.LockSupport.parkNanos(100_000_000);
                    superuser(
                            "UPDATE session.unlock_check SET state = 'EXPIRED', ended_at = now()"
                                    + " WHERE ctid = (SELECT min(ctid) FROM session.unlock_check"
                                    + " WHERE state = 'STARTED' AND sub = '"
                                    + sub
                                    + "')");
                });
    }

    public static void superuser(String sql) {
        try {
            TestDatabase.shared().asSuperuser(sql);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> orders(OneConnection connection, String a, String b) {
        List<String> all = new ArrayList<>(list(connection, a, ORDERS));
        all.addAll(list(connection, b, ORDERS));
        return all;
    }

    private static String plan(OneConnection connection, String sub) {
        List<String> plans = new ArrayList<>();
        for (String table :
                List.of("session.unlock_check", "vault.unlock_method", "vault.data_key")) {
            String first =
                    list(connection, sub, "EXPLAIN (COSTS OFF) SELECT * FROM " + table).getFirst();
            plans.add(first);
        }
        return plans.toString();
    }

    private static List<String> list(OneConnection connection, String sub, String sql) {
        return connection.asUser(sub, tx -> tx.list(sql, Binder.NONE, row -> row.getString(1)));
    }
}
