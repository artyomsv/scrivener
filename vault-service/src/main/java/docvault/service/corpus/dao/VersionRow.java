package docvault.service.corpus.dao;

import docvault.service.corpus.OfficialFile;
import docvault.service.corpus.OfficialText;
import docvault.service.corpus.SourceId;
import docvault.service.corpus.SourceVersion;
import docvault.service.corpus.SourceVersionId;
import docvault.service.corpus.SourceVersionState;
import docvault.service.corpus.Validity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/** Makes a {@link SourceVersion} from a row with all its columns. */
final class VersionRow {

    private VersionRow() {}

    static SourceVersion read(ResultSet row) throws SQLException {
        return new SourceVersion(
                new SourceVersionId(row.getObject("id", UUID.class)),
                new SourceId(row.getObject("source_id", UUID.class)),
                row.getInt("number"),
                SourceVersionState.valueOf(row.getString("state")),
                validity(row),
                file(row),
                text(row),
                Optional.ofNullable(row.getBytes("signature")),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                time(row, "approved_at"));
    }

    private static Validity validity(ResultSet row) throws SQLException {
        Integer toYear = row.getObject("valid_to_year", Integer.class);
        return new Validity(
                row.getInt("valid_from_year"),
                toYear == null ? OptionalInt.empty() : OptionalInt.of(toYear),
                Optional.ofNullable(row.getObject("valid_from", LocalDate.class)),
                Optional.ofNullable(row.getObject("valid_to", LocalDate.class)),
                row.getObject("downloaded_on", LocalDate.class),
                Optional.ofNullable(row.getString("need_id")));
    }

    /** The columns of a file are written together, so one of them speaks for all. */
    private static Optional<OfficialFile> file(ResultSet row) throws SQLException {
        byte[] hash = row.getBytes("file_sha256");
        if (hash == null) {
            return Optional.empty();
        }
        return Optional.of(
                new OfficialFile(
                        row.getString("media_type"),
                        row.getInt("file_bytes"),
                        hash,
                        row.getObject("file_object", UUID.class)));
    }

    private static Optional<OfficialText> text(ResultSet row) throws SQLException {
        byte[] hash = row.getBytes("text_sha256");
        if (hash == null) {
            return Optional.empty();
        }
        return Optional.of(
                new OfficialText(
                        hash, row.getInt("page_count"), row.getObject("text_object", UUID.class)));
    }

    private static Optional<Instant> time(ResultSet row, String column) throws SQLException {
        return Optional.ofNullable(row.getObject(column, OffsetDateTime.class))
                .map(OffsetDateTime::toInstant);
    }
}
