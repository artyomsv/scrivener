package docvault.service.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Says which rows differ and never what is in them. */
final class RowChanges {

    private RowChanges() {}

    /**
     * For example "vault.vault (row 1 of 1 is gone, row 1 of 1 is new)". A changed row is one that
     * is gone and one that is new. A row starts with the name of its table.
     */
    static String between(List<String> before, List<String> after) {
        Set<String> tables = new TreeSet<>();
        before.forEach(row -> tables.add(tableOf(row)));
        after.forEach(row -> tables.add(tableOf(row)));
        List<String> changes = new ArrayList<>();
        for (String table : tables) {
            List<String> old = rowsOf(table, before);
            List<String> now = rowsOf(table, after);
            List<String> rows = new ArrayList<>(onlyIn(old, now, "gone"));
            rows.addAll(onlyIn(now, old, "new"));
            if (!rows.isEmpty()) {
                changes.add(table + " (" + String.join(", ", rows) + ")");
            } else if (!old.equals(now)) {
                changes.add(table + " (the same rows in another number or order)");
            }
        }
        return String.join(", ", changes);
    }

    private static List<String> onlyIn(List<String> rows, List<String> others, String what) {
        List<String> found = new ArrayList<>();
        for (int place = 0; place < rows.size(); place++) {
            if (!others.contains(rows.get(place))) {
                found.add("row %d of %d is %s".formatted(place + 1, rows.size(), what));
            }
        }
        return found;
    }

    private static List<String> rowsOf(String table, List<String> rows) {
        return rows.stream().filter(row -> tableOf(row).equals(table)).toList();
    }

    private static String tableOf(String row) {
        return row.split(" ", 2)[0];
    }
}
