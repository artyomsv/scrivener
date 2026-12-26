package docvault.service.db;

import java.io.IOException;

/** The whole content of the shared database, for a test that looks for a text in it. */
public final class AllRows {

    /** Each table of the database, also one of a later migration. */
    static final String ALL =
            """
            SELECT string_agg(
                     query_to_xml(format('SELECT * FROM %I.%I', n.nspname, c.relname),
                                  true, false, '')::text, '')
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r', 'p')
               AND n.nspname !~ '^(pg_|information_schema$)'
            """;

    /**
     * The tables with rows of users. Row-level security gives only those of the asking user. The
     * rows are sorted, because PostgreSQL can read a table in another order at any time.
     */
    private static final String OWN =
            """
            SELECT string_agg(
                     query_to_xml(format('SELECT * FROM %I.%I t ORDER BY t::text',
                                         n.nspname, c.relname),
                                  true, false, '')::text, '' ORDER BY c.oid)
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r', 'p')
               AND c.relrowsecurity
               AND has_table_privilege(c.oid, 'SELECT')
            """;

    private AllRows() {}

    public static String text() throws IOException, InterruptedException {
        return TestDatabase.shared().asSuperuser(ALL);
    }

    /** All rows that belong to this user. */
    public static String of(OneConnection connection, String sub) {
        return connection
                .asUser(sub, tx -> tx.one(OWN, Binder.NONE, row -> row.getString(1)))
                .orElseThrow();
    }
}
