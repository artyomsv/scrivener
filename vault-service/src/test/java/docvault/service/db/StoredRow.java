package docvault.service.db;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One row, for a comparison.
 *
 * @param key what stays the same when the row changes
 * @param columns a digest of each value, so the report of a test shows no content
 */
public record StoredRow(String table, String key, Map<String, String> columns) {

    /** "table key column=digest column=digest". */
    static StoredRow parse(String line) {
        List<String> parts = List.of(line.split(" ", -1));
        Map<String, String> columns = new TreeMap<>();
        for (String column : parts.subList(2, parts.size())) {
            String[] pair = column.split("=", 2);
            columns.put(pair[0], pair[1]);
        }
        return new StoredRow(parts.get(0), parts.get(1), columns);
    }

    /**
     * Which rows came, went or changed, with the names of the columns. For example "vault.vault: 1
     * of 1 rows changed in state, version". Empty only when both lists are the same.
     */
    public static String changes(List<StoredRow> before, List<StoredRow> after) {
        if (before.equals(after)) {
            return "";
        }
        List<String> changes = new ArrayList<>();
        Stream.concat(before.stream(), after.stream())
                .map(StoredRow::table)
                .distinct()
                .sorted()
                .forEach(table -> addChanges(changes, table, of(table, before), of(table, after)));
        return changes.isEmpty()
                ? "the same rows in another order or number"
                : String.join("; ", changes);
    }

    private static void addChanges(
            List<String> changes,
            String table,
            Map<String, StoredRow> before,
            Map<String, StoredRow> after) {
        before.forEach((key, row) -> {
            StoredRow now = after.get(key);
            if (now == null) {
                changes.add(table + ": 1 of " + before.size() + " rows went");
            } else if (!now.equals(row)) {
                changes.add(
                        "%s: 1 of %d rows changed in %s"
                                .formatted(table, before.size(), differences(row, now)));
            }
        });
        after.keySet().stream()
                .filter(key -> !before.containsKey(key))
                .forEach(key -> changes.add(table + ": 1 of " + after.size() + " rows came"));
    }

    private static String differences(StoredRow before, StoredRow after) {
        TreeSet<String> names = new TreeSet<>(before.columns().keySet());
        names.addAll(after.columns().keySet());
        return names.stream()
                .filter(name ->
                        !Objects.equals(before.columns().get(name), after.columns().get(name)))
                .collect(Collectors.joining(", "));
    }

    private static Map<String, StoredRow> of(String table, List<StoredRow> rows) {
        Map<String, StoredRow> found = new LinkedHashMap<>();
        rows.stream()
                .filter(row -> row.table().equals(table))
                .forEach(row -> found.put(row.key(), row));
        return found;
    }
}
