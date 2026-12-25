package docvault.service.corpus.dao;

import docvault.service.corpus.CorpusAction;
import docvault.service.corpus.CorpusEvent;
import docvault.service.corpus.CorpusReleaseId;
import docvault.service.corpus.SourceId;
import docvault.service.corpus.SourceVersionId;
import docvault.service.db.Tx;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The table corpus.corpus_event (docs/spec/02, section 5). It only grows. */
@Singleton
public class CorpusEventDao {

    /** The editor is the user of the transaction, never an argument. */
    private static final String ADD =
            """
            INSERT INTO corpus.corpus_event (editor_sub, action, source_id, version_id, release_id)
            VALUES (current_setting('docvault.sub'), ?, ?, ?, ?)
            """;

    private static final String OF_SOURCE =
            """
            SELECT at, editor_sub, action, source_id, version_id, release_id
              FROM corpus.corpus_event
             WHERE source_id = ? ORDER BY id DESC
            """;

    /**
     * Adds a line for the user of this transaction.
     *
     * @param release the release that this step made
     */
    public void add(
            Tx tx,
            CorpusAction action,
            SourceId source,
            Optional<SourceVersionId> version,
            Optional<CorpusReleaseId> release) {
        tx.update(
                ADD,
                statement -> {
                    statement.setString(1, action.name());
                    statement.setObject(2, source.value());
                    statement.setObject(
                            3, version.map(SourceVersionId::value).orElse(null), Types.OTHER);
                    statement.setObject(
                            4, release.map(CorpusReleaseId::value).orElse(null), Types.OTHER);
                });
    }

    /** The newest line first. */
    public List<CorpusEvent> ofSource(Tx tx, SourceId source) {
        return tx.list(
                OF_SOURCE,
                statement -> statement.setObject(1, source.value()),
                CorpusEventDao::read);
    }

    private static CorpusEvent read(ResultSet row) throws SQLException {
        return new CorpusEvent(
                row.getObject("at", OffsetDateTime.class).toInstant(),
                row.getString("editor_sub"),
                CorpusAction.valueOf(row.getString("action")),
                new SourceId(row.getObject("source_id", UUID.class)),
                Optional.ofNullable(row.getObject("version_id", UUID.class))
                        .map(SourceVersionId::new),
                Optional.ofNullable(row.getObject("release_id", UUID.class))
                        .map(CorpusReleaseId::new));
    }
}
