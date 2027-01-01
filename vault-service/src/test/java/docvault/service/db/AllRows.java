package docvault.service.db;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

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
     * The tables with rows of users. Row-level security gives only those of the asking user. A line
     * is the name of the table, a digest of the primary key and one of each column. Without a
     * primary key, the whole row is the key.
     */
    private static final String OWN =
            """
            SELECT own.line::text
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
             CROSS JOIN LATERAL unnest(xpath('//line/text()', query_to_xml(
                     format('SELECT %L || '' '' || md5(%s) || (SELECT string_agg('
                              || ' '' '' || e.key || ''='' || coalesce(md5(e.value), ''null''),'
                              || ' '''' ORDER BY e.key) FROM jsonb_each_text(to_jsonb(r.*)) AS e)'
                              || ' AS line FROM %I.%I AS r',
                            n.nspname || '.' || c.relname,
                            coalesce(
                              (SELECT 'ROW(' || string_agg('r.' || quote_ident(a.attname), ', '
                                                           ORDER BY a.attnum) || ')::text'
                                 FROM pg_index i
                                 JOIN pg_attribute a ON a.attrelid = i.indrelid
                                                    AND a.attnum = ANY (i.indkey)
                                WHERE i.indrelid = c.oid AND i.indisprimary),
                              '(r.*)::text'),
                            n.nspname, c.relname),
                     true, false, ''))) AS own (line)
             WHERE c.relkind IN ('r', 'p')
               AND c.relrowsecurity
               AND has_table_privilege(c.oid, 'SELECT')
             ORDER BY own.line::text COLLATE "C"
            """;

    private AllRows() {}

    public static String text() throws IOException, InterruptedException {
        return TestDatabase.shared().asSuperuser(ALL);
    }

    /**
     * What the access log has for this random log ID, the oldest line first. Also when the user is
     * gone: then no role of the service sees these lines.
     */
    public static List<String> actionsOf(String logUserId)
            throws IOException, InterruptedException {
        return TestDatabase.shared()
                .asSuperuser(
                        "SELECT action FROM audit.access_log WHERE log_user_id = '%s' ORDER BY id"
                                .formatted(UUID.fromString(logUserId)))
                .lines()
                .filter(line -> !line.isBlank())
                .toList();
    }

    /**
     * The same, with each byte of a locked value as two hex digits. So bytes can be found in it.
     */
    public static String textWithBytes() throws IOException, InterruptedException {
        return TestDatabase.shared().asSuperuser("SET xmlbinary = 'hex'; " + ALL);
    }

    /** The rows that belong to this user, always in the same order. */
    public static List<StoredRow> of(OneConnection connection, String sub) {
        return connection.asUser(
                sub, tx -> tx.list(OWN, Binder.NONE, row -> StoredRow.parse(row.getString(1))));
    }
}
