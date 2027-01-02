package docvault.service.export;

import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.AccessLogEntry;
import docvault.service.export.CsvCell.EmptyCell;
import docvault.service.export.CsvTable.Column;
import docvault.service.export.CsvTable.Kind;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The own lines of the access log, the newest first (docs/spec/05, section 18.2). It reads the next
 * lines only when the ones before are in the ZIP, because nothing limits their number.
 */
final class OwnLogFile implements PartFile {

    static final String PATH = "data/access-log.csv";

    /** Where the lines come from. */
    interface Lines {

        /** The next ones below this ID, the newest first. Empty after the last one. */
        List<AccessLogEntry> before(long id);
    }

    private static final CsvTable TABLE =
            new CsvTable(
                    List.of(
                            new Column("time_utc", Kind.TEXT),
                            new Column("action", Kind.TEXT),
                            new Column("reason", Kind.TEXT),
                            new Column("text_de", Kind.TEXT),
                            new Column("text_en", Kind.TEXT),
                            new Column("record", Kind.TEXT),
                            new Column("session", Kind.TEXT)));

    private final Lines lines;

    OwnLogFile(Lines lines) {
        this.lines = lines;
    }

    @Override
    public void writeTo(PartZip zip) throws IOException {
        zip.begin(PATH);
        byte[] head = TABLE.head();
        zip.write(head, head.length);
        List<AccessLogEntry> next = lines.before(Long.MAX_VALUE);
        while (!next.isEmpty()) {
            for (AccessLogEntry line : next) {
                byte[] row = row(line);
                zip.write(row, row.length);
            }
            next = lines.before(next.getLast().id());
        }
        zip.end();
    }

    static byte[] row(AccessLogEntry line) {
        AccessEvent event = line.event();
        AccessAction action = event.action();
        LogText text = LogText.of(action);
        return TABLE.row(
                List.of(
                        CsvCell.of(line.at().toString()),
                        CsvCell.of(action.name()),
                        event.reason()
                                .map(reason -> CsvCell.of(reason.name()))
                                .orElseGet(EmptyCell::new),
                        CsvCell.of(
                                text.german()
                                        + event.reason()
                                                .map(reason -> ": " + LockText.of(reason).german())
                                                .orElse("")),
                        CsvCell.of(
                                text.english()
                                        + event.reason()
                                                .map(reason -> ": " + LockText.of(reason).english())
                                                .orElse("")),
                        id(event.recordId()),
                        id(event.sessionId())));
    }

    private static CsvCell id(Optional<UUID> id) {
        return id.map(value -> CsvCell.of(value.toString())).orElseGet(EmptyCell::new);
    }
}
