package docvault.stack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A CSV file, as a spreadsheet reads it with the semicolon as the separator. */
final class ExportTable {

    private ExportTable() {}

    /** One map for each row, with the names of the first line. An empty cell is an empty text. */
    static List<Map<String, String>> rows(String text) {
        List<List<String>> lines = lines(text.replace("\uFEFF", ""));
        List<String> names = lines.removeFirst();
        List<Map<String, String>> rows = new ArrayList<>();
        for (List<String> line : lines) {
            if (line.size() != names.size()) {
                throw new AssertionError("a row has " + line.size() + " cells: " + line);
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int cell = 0; cell < line.size(); cell++) {
                row.put(names.get(cell), line.get(cell));
            }
            rows.add(row);
        }
        return rows;
    }

    private static List<List<String>> lines(String text) {
        List<List<String>> lines = new ArrayList<>();
        List<String> line = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean isQuoted = false;
        for (int at = 0; at < text.length(); at++) {
            char sign = text.charAt(at);
            if (sign == '"') {
                // Two of them inside of a text are one.
                boolean isText = isQuoted && at + 1 < text.length() && text.charAt(at + 1) == '"';
                if (isText) {
                    cell.append(sign);
                    at++;
                } else {
                    isQuoted = !isQuoted;
                }
            } else if (isQuoted || (sign != ';' && sign != '\r' && sign != '\n')) {
                cell.append(sign);
            } else if (sign != '\r') {
                line.add(cell.toString());
                cell.setLength(0);
                if (sign == '\n') {
                    lines.add(line);
                    line = new ArrayList<>();
                }
            }
        }
        return lines;
    }
}
