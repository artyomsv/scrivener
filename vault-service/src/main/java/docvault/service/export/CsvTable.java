package docvault.service.export;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Writes a table as CSV (part 05, section 18.3). It gives one line after the other, so a caller
 * never needs the whole file in memory.
 */
final class CsvTable {

    enum Kind {
        TEXT,
        NUMBER
    }

    record Column(String name, Kind kind) {}

    /** Without it, a spreadsheet reads umlauts in the wrong way. */
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    private static final String LINE_END = "\r\n";

    /** A spreadsheet runs a text that starts with one of these signs. */
    private static final String STARTS_A_FORMULA = "=+-@\t\r\n";

    /** Signs that nobody sees, for example U+202E, which turns the text after it around. */
    private static final Pattern HIDDEN =
            Pattern.compile("[\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}[\\p{Cc}&&[^\t\r\n]]]");

    private final List<Column> columns;

    CsvTable(List<Column> columns) {
        this.columns = List.copyOf(columns);
    }

    /** The first bytes of the file: the byte order mark and the names of the columns. */
    byte[] head() {
        return bytes(
                BYTE_ORDER_MARK
                        + columns.stream()
                                .map(column -> text(column.name()))
                                .collect(Collectors.joining(";")));
    }

    byte[] row(List<CsvCell> cells) {
        if (cells.size() != columns.size()) {
            throw new IllegalArgumentException(
                    cells.size() + " cells for " + columns.size() + " columns");
        }
        return bytes(
                IntStream.range(0, cells.size())
                        .mapToObj(index -> write(columns.get(index), cells.get(index)))
                        .collect(Collectors.joining(";")));
    }

    private static String write(Column column, CsvCell cell) {
        return switch (cell) {
            case CsvCell.EmptyCell() -> "";
            case CsvCell.TextCell(String value) when column.kind() == Kind.TEXT -> text(value);
            case CsvCell.NumberCell(BigDecimal value) when column.kind() == Kind.NUMBER ->
                    value.toPlainString();
            case CsvCell.TextCell _, CsvCell.NumberCell _ ->
                    throw new IllegalArgumentException("Wrong kind of cell in " + column.name());
        };
    }

    private static String text(String value) {
        String visible = HIDDEN.matcher(value).replaceAll("_");
        boolean runs = !visible.isEmpty() && STARTS_A_FORMULA.indexOf(visible.charAt(0)) >= 0;
        return '"' + (runs ? "'" : "") + visible.replace("\"", "\"\"") + '"';
    }

    private static byte[] bytes(String line) {
        return (line + LINE_END).getBytes(StandardCharsets.UTF_8);
    }
}
