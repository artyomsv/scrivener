package docvault.service.db;

import java.io.IOException;
import java.util.List;

/**
 * The whole content of the shared database, for a test that looks for a text in it or compares it.
 * The rows are in the order of their text. Without an order, PostgreSQL gives the same rows in
 * another order after an automatic ANALYZE, and that would look like a change.
 */
public final class AllRows {

    /** Each table of the database, also one of a later migration. */
    static final String ALL =
            """
            SELECT string_agg(
                     query_to_xml(format('SELECT * FROM %I.%I AS r'
                                           || ' ORDER BY (r.*)::text COLLATE "C"',
                                         n.nspname, c.relname),
                                  true, false, '')::text, '' ORDER BY c.oid)
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r', 'p')
               AND n.nspname !~ '^(pg_|information_schema$)'
            """;

    /**
     * The tables with rows of users. Row-level security gives only those of the asking user. A row
     * is the name of its table and a digest, so the report of a test shows no content.
     */
    private static final String OWN =
            """
            SELECT own.line::text
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             CROSS JOIN LATERAL unnest(xpath('//line/text()', query_to_xml(
                     format('SELECT %L || '' '' || md5((r.*)::text) AS line FROM %I.%I AS r'
                              || ' ORDER BY (r.*)::text COLLATE "C"',
                            n.nspname || '.' || c.relname, n.nspname, c.relname),
                     true, false, ''))) WITH ORDINALITY AS own (line, place)
             WHERE c.relkind IN ('r', 'p')
               AND c.relrowsecurity
               AND has_table_privilege(c.oid, 'SELECT')
             ORDER BY c.oid, own.place
            """;

    private AllRows() {}

    public static String text() throws IOException, InterruptedException {
        return TestDatabase.shared().asSuperuser(ALL);
    }

    /** One text for each row that belongs to this user. */
    public static List<String> of(OneConnection connection, String sub) {
        return connection.asUser(sub, tx -> tx.list(OWN, Binder.NONE, row -> row.getString(1)));
    }
}
