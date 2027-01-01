package docvault.service.export;

import docvault.service.document.KeptOriginal.Missing;
import docvault.service.export.CsvCell.EmptyCell;
import docvault.service.export.CsvTable.Column;
import docvault.service.export.CsvTable.Kind;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The originals of a part that are not in its ZIP, each with its number and the reason. The ZIP
 * gets the list only when there is one (docs/spec/05, section 18.2).
 */
final class MissingOriginals {

    static final String FILE = "missing.csv";

    private static final CsvTable TABLE =
            new CsvTable(
                    List.of(
                            new Column("number", Kind.NUMBER),
                            new Column("name", Kind.TEXT),
                            new Column("reason", Kind.TEXT)));

    private final List<byte[]> rows = new ArrayList<>();

    void add(int number, Missing original) {
        // Planted fault 8: a deleted original is missing in silence.
        if (original.reason() == docvault.service.document.KeptOriginal.Reason.DELETED) {
            return;
        }
        rows.add(
                TABLE.row(
                        List.of(
                                CsvCell.of(BigDecimal.valueOf(number)),
                                original.name().map(CsvCell::of).orElseGet(EmptyCell::new),
                                CsvCell.of(original.reason().toString()))));
    }

    void writeTo(PartZip zip) throws IOException {
        if (rows.isEmpty()) {
            return;
        }
        zip.begin(FILE);
        byte[] head = TABLE.head();
        zip.write(head, head.length);
        for (byte[] row : rows) {
            zip.write(row, row.length);
        }
        zip.end();
    }
}
