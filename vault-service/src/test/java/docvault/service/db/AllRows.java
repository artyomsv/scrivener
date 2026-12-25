package docvault.service.db;

import java.io.IOException;

/** The whole content of the shared database, for a test that looks for a text in it. */
public final class AllRows {

    /** Each table of the database, also one of a later migration. */
    private static final String ALL =
            """
            SELECT string_agg(
                     query_to_xml(format('SELECT * FROM %I.%I', n.nspname, c.relname),
                                  true, false, '')::text, '')
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r', 'p')
               AND n.nspname !~ '^(pg_|information_schema$)'
            """;

    private AllRows() {}

    public static String text() throws IOException, InterruptedException {
        return TestDatabase.shared().asSuperuser(ALL);
    }
}
