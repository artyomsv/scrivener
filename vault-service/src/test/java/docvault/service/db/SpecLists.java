package docvault.service.db;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The lists of the documents with which the tests compare the database. */
final class SpecLists {

    /** One row of architecture.md, section 4.9: the parts of both cells between the commas. */
    record Fields(Set<String> readable, Set<String> locked) {}

    private static final String README = "spec/README.md";
    private static final String DATA_MODEL = "spec/02-data-model.md";
    private static final String OPERATE = "spec/09-build-deploy-operate.md";
    private static final String RESTORE = "## 21. Restore";

    private static final Pattern TABLE_NAME = Pattern.compile("`(\\w+\\.\\w+)`");

    private static final Pattern VAULT_ON_INSERT =
            Pattern.compile("CREATE POLICY own_vault ON (\\S+) AS RESTRICTIVE FOR INSERT");

    private SpecLists() {}

    /** The access code of each table, for example V+W (README, section 7). */
    static Map<String, String> access() {
        return tables(README, "## 7. Database tables").entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, row -> row.getValue().get(1)));
    }

    /** The tables with the policy "own_vault" (part 02, section 7.1). */
    static Set<String> vaultOnInsert() {
        String text = section(DATA_MODEL, "### 7.1 Application role");
        return found(
                VAULT_ON_INSERT
                        .matcher(text)
                        .results()
                        .map(result -> result.group(1))
                        .collect(Collectors.toSet()),
                "own_vault");
    }

    /** The cells SELECT, INSERT, UPDATE and DELETE of each table (part 02, section 7.2). */
    static Map<String, List<String>> workerRights() {
        return tables(DATA_MODEL, "### 7.2 Worker role: the complete list of its columns");
    }

    /** The tables that after-restore.sql changes (part 09, section 21). */
    static Set<String> changedAfterRestore() {
        return found(tables(OPERATE, RESTORE).keySet(), "of changed tables");
    }

    /** The tables that a restore leaves as they are, from the same section. */
    static Set<String> keptAfterRestore() {
        Set<String> names =
                section(OPERATE, RESTORE)
                        .lines()
                        .filter(line -> line.startsWith("All other tables stay as they are: "))
                        .flatMap(line -> TABLE_NAME.matcher(line).results())
                        .map(result -> result.group(1))
                        .collect(Collectors.toSet());
        return found(names, "of kept tables");
    }

    /** The statement of part 02, section 6, that makes this table. */
    static String createTable(String table) {
        String start = "CREATE TABLE " + table + " (";
        String text =
                lines(DATA_MODEL)
                        .dropWhile(line -> !line.equals(start))
                        .takeWhile(line -> !line.equals(");"))
                        .collect(Collectors.joining("\n"));
        if (text.isEmpty()) {
            throw new IllegalStateException("The documents have no table " + table);
        }
        return text + "\n);";
    }

    static Map<String, Fields> fields() {
        return rows("architecture.md", "## 4.9 Data").stream()
                .filter(cells -> !cells.getFirst().equals("Record"))
                .collect(
                        Collectors.toMap(
                                List::getFirst,
                                cells -> new Fields(parts(cells.get(1)), parts(cells.get(2)))));
    }

    private static Set<String> parts(String cell) {
        return Set.copyOf(Arrays.asList(cell.replace("`", "").split(", ", -1)));
    }

    /** The rows that start with the name of a table, each without its first cell. */
    private static Map<String, List<String>> tables(String file, String heading) {
        return rows(file, heading).stream()
                .filter(cells -> TABLE_NAME.matcher(cells.getFirst()).matches())
                .collect(
                        Collectors.toMap(
                                cells -> cells.getFirst().replace("`", ""),
                                cells -> cells.subList(1, cells.size())));
    }

    private static List<List<String>> rows(String file, String heading) {
        List<List<String>> rows =
                section(file, heading)
                        .lines()
                        .filter(line -> line.startsWith("|") && !line.startsWith("|--"))
                        .map(line -> line.substring(1, line.lastIndexOf('|')).split("\\|", -1))
                        .map(cells -> Arrays.stream(cells).map(String::strip).toList())
                        .toList();
        return found(rows, heading);
    }

    /** The lines below the heading, up to the next heading. */
    private static String section(String file, String heading) {
        return lines(file)
                .dropWhile(line -> !line.equals(heading))
                .skip(1)
                .takeWhile(line -> !line.startsWith("#"))
                .collect(Collectors.joining("\n"));
    }

    private static Stream<String> lines(String file) {
        try {
            return Files.readAllLines(Path.of("../docs", file)).stream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A search that finds nothing is a fault of the search, never a good answer. */
    private static <T extends Collection<?>> T found(T values, String what) {
        if (values.isEmpty()) {
            throw new IllegalStateException("The documents have no list " + what);
        }
        return values;
    }
}
