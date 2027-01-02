package docvault.service.export;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads a table of an export as another program does: by its quotes, separators and line ends. */
final class CsvRows {

    private CsvRows() {}

    /** Each row by the names of its columns. */
    static List<Map<String, String>> of(String table) {
        List<List<String>> lines = lines(table);
        List<String> head = lines.getFirst();
        List<Map<String, String>> rows = new ArrayList<>();
        for (List<String> line : lines.subList(1, lines.size())) {
            if (line.size() != head.size()) {
                throw new IllegalArgumentException("a row with " + line.size() + " cells");
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int column = 0; column < head.size(); column++) {
                row.put(head.get(column), line.get(column));
            }
            rows.add(row);
        }
        return rows;
    }

    private static List<List<String>> lines(String table) {
        List<List<String>> lines = new ArrayList<>();
        List<String> line = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean isQuoted = false;
        for (int place = 0; place < table.length(); place++) {
            char sign = table.charAt(place);
            boolean isDouble = isQuoted && table.startsWith("\"\"", place);
            if (isDouble) {
                cell.append(sign);
                place++;
            } else if (sign == '"') {
                isQuoted = !isQuoted;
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
