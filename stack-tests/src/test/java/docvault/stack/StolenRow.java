package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One row of a dump that the superuser takes.
 *
 * @param table with its schema
 * @param number its place in the table, for a message
 * @param cells the columns that are not NULL, as PostgreSQL writes them in JSON
 */
// holds content
record StolenRow(String table, int number, Map<String, String> cells) {

    /** PostgreSQL writes bytes as hexadecimal text with this start. */
    private static final String BYTES = "\\x";

    private static final String TABLES =
            """
            SELECT format('%I.%I', schemaname, tablename) FROM pg_tables
              WHERE schemaname NOT IN ('pg_catalog', 'information_schema') ORDER BY 1
            """;

    /** One line for each cell: table, row, column, and the value in hexadecimal form. */
    private static final String CELLS =
            """
            SELECT '%1$s ' || r || ' ' || key || ' ' || encode(convert_to(value, 'UTF8'), 'hex')
              FROM (SELECT row_number() OVER () AS r, to_jsonb(t) AS j FROM %1$s t) q,
                jsonb_each_text(j) WHERE value IS NOT NULL
            """;

    /** All rows of all tables, also of the schema "session". */
    static List<StolenRow> of(String postgres, String database) throws IOException {
        List<String> tables = Docker.ask(postgres, database, TABLES).lines().toList();
        if (tables.isEmpty()) {
            return new ArrayList<>();
        }
        String all = String.join(" UNION ALL ", tables.stream().map(CELLS::formatted).toList());
        Map<String, StolenRow> rows = new LinkedHashMap<>();
        for (String line : Docker.ask(postgres, database, all).lines().toList()) {
            String[] words = line.split(" ", -1);
            rows.computeIfAbsent(
                            words[0] + " " + words[1],
                            name ->
                                    new StolenRow(
                                            words[0],
                                            Integer.parseInt(words[1]),
                                            new LinkedHashMap<>()))
                    .cells()
                    .put(words[2], new String(HexFormat.of().parseHex(words[3]), UTF_8));
        }
        return new ArrayList<>(rows.values());
    }

    boolean isBytes(String column) {
        return cells.getOrDefault(column, "").startsWith(BYTES);
    }

    byte[] bytes(String column) {
        return HexFormat.of().parseHex(cells.get(column).substring(BYTES.length()));
    }

    UUID id(String column) {
        return UUID.fromString(cells.get(column));
    }

    int number(String column) {
        return Integer.parseInt(cells.get(column));
    }

    /** The vault of the row. A row without one gives null. */
    String vault() {
        return cells.get(table.equals("vault.vault") ? "id" : "vault_id");
    }

    @Override
    public String toString() {
        return table + " " + number;
    }
}
