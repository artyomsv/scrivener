package docvault.stack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * All columns of the database of the app, and what the test knows about them. The list of the
 * readable and locked columns is the one of T-ARC-11. Each column with readable bytes is named here
 * too, because such a column could hold a key.
 */
final class StolenColumns {

    /** Public keys, check values, lookup values, hashes and signatures. */
    private static final Set<String> READABLE_BYTES =
            Set.of(
                    "vault.vault.method_list_check",
                    "vault.unlock_method.public_key",
                    "vault.idempotency_key.key_hash",
                    "vault.idempotency_key.body_check",
                    "session.vault_session.lookup_id",
                    "corpus.source_version.file_sha256",
                    "corpus.source_version.text_sha256",
                    "corpus.source_version.signature",
                    "corpus.corpus_release.bundle_sha256",
                    "corpus.corpus_release.signature");

    /** Flyway owns this table. */
    private static final String FLYWAY = "ops.flyway_schema_history.";

    private static final String OF_THE_DATABASE =
            """
            SELECT format('%s.%s.%s %s', n.nspname, c.relname, a.attname,
                          format_type(a.atttypid, a.atttypmod))
              FROM pg_class c
              JOIN pg_namespace n ON n.oid = c.relnamespace
              JOIN pg_attribute a ON a.attrelid = c.oid
             WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f')
               AND a.attnum > 0 AND NOT a.attisdropped
               AND n.nspname !~ '^(pg_|information_schema$)'
            """;

    /** Each column of the list, and true for a locked one. */
    private final Map<String, Boolean> known;

    private StolenColumns(Map<String, Boolean> known) {
        this.known = known;
    }

    /** The lines are "table,column,class" and more, and the first one holds the titles. */
    static StolenColumns ofTheList() throws IOException {
        Map<String, Boolean> known = new TreeMap<>();
        List<String> lines = Files.readAllLines(Path.of(System.getProperty("docvault.columns")));
        for (String line : lines.subList(1, lines.size())) {
            String[] words = line.split(",", 4);
            known.put(words[0] + "." + words[1], words[2].equals("LOCKED"));
        }
        return new StolenColumns(known);
    }

    /** The type of each column of the running database. */
    static Map<String, String> ofTheDatabase(String postgres) throws IOException {
        return Docker.ask(postgres, OF_THE_DATABASE)
                .lines()
                .map(line -> line.split(" ", 2))
                .collect(Collectors.toMap(words -> words[0], words -> words[1]));
    }

    /** What the list and the database do not have in common, and bytes that nobody described. */
    Set<String> faults(Map<String, String> types) {
        Set<String> faults = new TreeSet<>();
        types.forEach((column, type) -> {
            if (column.startsWith(FLYWAY)) {
                return;
            }
            if (!known.containsKey(column)) {
                faults.add(column + " is unknown");
            } else if (type.equals("bytea") != hasBytes(column)) {
                faults.add(column + " has the type " + type);
            }
        });
        known.keySet().stream()
                .filter(column -> !types.containsKey(column))
                .forEach(column -> faults.add(column + " is not in the database"));
        return faults;
    }

    private boolean hasBytes(String column) {
        return isLocked(column) || isReadableBytes(column);
    }

    boolean isLocked(String column) {
        return known.getOrDefault(column, false);
    }

    boolean isReadableBytes(String column) {
        return READABLE_BYTES.contains(column);
    }

    Set<String> locked() {
        return known.keySet().stream()
                .filter(this::isLocked)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
