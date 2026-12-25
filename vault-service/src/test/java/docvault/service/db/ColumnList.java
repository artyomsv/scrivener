package docvault.service.db;

import docvault.service.db.Catalog.Column;
import docvault.service.db.SpecLists.Fields;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Compares three lists (part 02, section 16.1): the columns of the database, the file columns.csv,
 * and the table of architecture.md, section 4.9.
 */
final class ColumnList {

    private static final String HEAD = "table,column,class,row in 4.9,words in 4.9";

    private static final String READABLE = "READABLE";
    private static final String LOCKED = "LOCKED";

    /** A comma with an even number of quotes behind it is not inside a cell. */
    private static final Pattern COMMA = Pattern.compile(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)");

    /** Bytes that open nothing: hashes, public keys, and the names of part 02, section 16.1. */
    private static final Pattern READABLE_BYTES =
            Pattern.compile(
                    "\\w+_hash|\\w+_sha256|public_key|lookup_id|method_list_check|body_check"
                            + "|signature");

    /** One line of the file. */
    private record Line(String table, String column, String kind, String row, String words) {

        String name() {
            return table + "." + column;
        }

        boolean isSealed() {
            return column.startsWith("sealed_");
        }

        boolean hasPrefix() {
            return isSealed() || column.startsWith("locked_");
        }
    }

    private final List<Line> lines;
    private final Map<String, Fields> fields;
    private final List<String> faults = new ArrayList<>();

    private ColumnList(String file, Map<String, Fields> fields) {
        List<String> text = file.lines().toList();
        if (!text.getFirst().equals(HEAD)) {
            throw new IllegalStateException("columns.csv does not start with: " + HEAD);
        }
        this.lines = text.stream().skip(1).map(ColumnList::line).toList();
        this.fields = fields;
    }

    static List<String> faults(List<Column> database, String file, Map<String, Fields> fields) {
        ColumnList list = new ColumnList(file, fields);
        list.compareNames(database);
        list.compareTypes(database);
        list.lines.forEach(list::compareWords);
        list.findMissingFields();
        return list.faults;
    }

    private static Line line(String text) {
        List<String> cells =
                Arrays.stream(COMMA.split(text, -1)).map(cell -> cell.replace("\"", "")).toList();
        if (cells.size() != 5) {
            throw new IllegalStateException("columns.csv has a line without five cells: " + text);
        }
        return new Line(cells.get(0), cells.get(1), cells.get(2), cells.get(3), cells.get(4));
    }

    private void compareNames(List<Column> database) {
        Set<String> inFile = new TreeSet<>();
        for (Line line : lines) {
            if (!inFile.add(line.name())) {
                faults.add(line.name() + " is in columns.csv twice");
            }
        }
        Set<String> inDatabase = new TreeSet<>();
        database.forEach(column -> inDatabase.add(column.table() + "." + column.name()));
        for (String name : inDatabase) {
            if (!inFile.contains(name)) {
                faults.add(name + " is not in columns.csv");
            }
        }
        for (String name : inFile) {
            if (!inDatabase.contains(name)) {
                faults.add(name + " is in columns.csv and not in the database");
            }
        }
    }

    private void compareTypes(List<Column> database) {
        Map<String, String> types =
                database.stream()
                        .collect(
                                Collectors.toMap(
                                        column -> column.table() + "." + column.name(),
                                        Column::type));
        for (Line line : lines) {
            String type = types.getOrDefault(line.name(), "");
            boolean locked = line.kind().equals(LOCKED);
            if (!locked && !line.kind().equals(READABLE)) {
                faults.add(line.name() + " has the unknown class " + line.kind());
            }
            if (locked != line.hasPrefix()) {
                faults.add(line.name() + ": LOCKED needs locked_ or sealed_, and they need LOCKED");
            }
            if (locked && !type.isEmpty() && !type.equals("bytea")) {
                faults.add(line.name() + " is LOCKED and has the type " + type);
            }
            if (type.contains("bytea")
                    && !line.hasPrefix()
                    && !READABLE_BYTES.matcher(line.column()).matches()) {
                faults.add(line.name() + " has bytes and no prefix, and is not on the short list");
            }
        }
    }

    private void compareWords(Line line) {
        Fields row = fields.get(line.row());
        if (row == null) {
            faults.add(line.name() + ": 4.9 has no row " + line.row());
            return;
        }
        boolean locked = line.kind().equals(LOCKED);
        // A sealed key can stand in both cells: a thief can read it, but not open it.
        boolean mayBeReadable = !locked || line.isSealed();
        if (!(locked && row.locked().contains(line.words()))
                && !(mayBeReadable && row.readable().contains(line.words()))) {
            faults.add(line.name() + ": 4.9 does not have these words: " + line.words());
        }
    }

    /** The other direction: 4.9 promises no readable field that does not exist. */
    private void findMissingFields() {
        Map<String, Set<String>> used =
                lines.stream()
                        .collect(
                                Collectors.groupingBy(
                                        Line::row,
                                        Collectors.mapping(Line::words, Collectors.toSet())));
        for (String row : new TreeSet<>(used.keySet())) {
            Fields known = fields.get(row);
            if (known != null) {
                for (String words : new TreeSet<>(known.readable())) {
                    if (!used.get(row).contains(words)) {
                        faults.add("4.9, row " + row + ": no column for " + words);
                    }
                }
            }
        }
    }
}
