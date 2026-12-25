package docvault.service.corpus.dao;

import docvault.service.corpus.OfficialFile;
import docvault.service.corpus.OfficialText;
import docvault.service.corpus.SourceId;
import docvault.service.corpus.SourceVersion;
import docvault.service.corpus.SourceVersionId;
import docvault.service.corpus.Validity;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import jakarta.inject.Singleton;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The table corpus.source_version (docs/spec/02, section 5). Each change of a state names the state
 * before it. So the answer "false" means that another editor was faster.
 */
@Singleton
public class SourceVersionDao {

    /** Two new versions of one source wait for each other here, so each gets its own number. */
    private static final String LOCK_SOURCE =
            "SELECT id FROM corpus.source WHERE id = ? FOR UPDATE";

    private static final String ADD =
            """
            INSERT INTO corpus.source_version (id, source_id, number, valid_from_year,
                   valid_to_year, valid_from, valid_to, downloaded_on, need_id)
            VALUES (?, ?, (SELECT coalesce(max(number), 0) + 1 FROM corpus.source_version
                            WHERE source_id = ?), ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT =
            """
            SELECT id, source_id, number, state, valid_from_year, valid_to_year, valid_from,
                   valid_to, downloaded_on, need_id, media_type, file_bytes, file_sha256,
                   text_sha256, page_count, file_object, text_object, signature, created_at,
                   approved_at
              FROM corpus.source_version
            """;

    private static final String ONE = SELECT + " WHERE id = ?";

    private static final String LOCK_ONE = ONE + " FOR UPDATE";

    private static final String OF_SOURCE = SELECT + " WHERE source_id = ? ORDER BY number DESC";

    private static final String APPROVED =
            SELECT + " WHERE state = 'APPROVED' ORDER BY source_id, valid_from_year";

    /** The text belongs to the file before, so it goes. */
    private static final String STORE_FILE =
            """
            UPDATE corpus.source_version
               SET media_type = ?, file_bytes = ?, file_sha256 = ?, file_object = ?,
                   text_sha256 = NULL, page_count = NULL, text_object = NULL
             WHERE id = ? AND state = 'DRAFT'
            """;

    private static final String STORE_TEXT =
            """
            UPDATE corpus.source_version
               SET text_sha256 = ?, page_count = ?, text_object = ?
             WHERE id = ? AND state = 'DRAFT' AND file_sha256 = ?
            """;

    private static final String REPLACE =
            """
            UPDATE corpus.source_version SET state = 'REPLACED'
             WHERE source_id = ? AND valid_from_year = ? AND state = 'APPROVED'
            RETURNING id
            """;

    private static final String APPROVE =
            """
            UPDATE corpus.source_version
               SET state = 'APPROVED', signature = ?, approved_at = now()
             WHERE id = ? AND state = 'DRAFT'
            """;

    private static final String WITHDRAW =
            """
            UPDATE corpus.source_version SET state = 'WITHDRAWN'
             WHERE id = ? AND state IN ('APPROVED', 'REPLACED')
            """;

    /** Adds a DRAFT with the next number of its source. False when the source does not exist. */
    public boolean add(Tx tx, SourceVersionId id, SourceId source, Validity validity) {
        Optional<UUID> found =
                tx.one(LOCK_SOURCE, idOf(source.value()), row -> row.getObject("id", UUID.class));
        if (found.isEmpty()) {
            return false;
        }
        tx.update(ADD, statement -> bindNew(statement, id, source, validity));
        return true;
    }

    private static void bindNew(
            PreparedStatement statement, SourceVersionId id, SourceId source, Validity validity)
            throws SQLException {
        statement.setObject(1, id.value());
        statement.setObject(2, source.value());
        statement.setObject(3, source.value());
        statement.setInt(4, validity.fromYear());
        if (validity.toYear().isPresent()) {
            statement.setInt(5, validity.toYear().getAsInt());
        } else {
            statement.setNull(5, Types.INTEGER);
        }
        statement.setObject(6, validity.from().orElse(null), Types.DATE);
        statement.setObject(7, validity.to().orElse(null), Types.DATE);
        statement.setObject(8, validity.downloadedOn());
        statement.setString(9, validity.needId().orElse(null));
    }

    public Optional<SourceVersion> one(Tx tx, SourceVersionId id) {
        return tx.one(ONE, idOf(id.value()), VersionRow::read);
    }

    /** The same as {@link #one}. Nobody else changes the version until the transaction ends. */
    public Optional<SourceVersion> lock(Tx tx, SourceVersionId id) {
        return tx.one(LOCK_ONE, idOf(id.value()), VersionRow::read);
    }

    /** All versions of a source, the newest first. */
    public List<SourceVersion> ofSource(Tx tx, SourceId source) {
        return tx.list(OF_SOURCE, idOf(source.value()), VersionRow::read);
    }

    /** The approved versions of all sources: the content of the next release. */
    public List<SourceVersion> approved(Tx tx) {
        return tx.list(APPROVED, Binder.NONE, VersionRow::read);
    }

    /** False when the version is no DRAFT. A new file removes the text of the file before. */
    public boolean storeFile(Tx tx, SourceVersionId id, OfficialFile file) {
        return changesOne(
                tx,
                STORE_FILE,
                statement -> {
                    statement.setString(1, file.mediaType());
                    statement.setInt(2, file.bytes());
                    statement.setBytes(3, file.sha256());
                    statement.setObject(4, file.object());
                    statement.setObject(5, id.value());
                });
    }

    /** False when the version is no DRAFT, or when its file has another hash than this one. */
    public boolean storeText(Tx tx, SourceVersionId id, byte[] fileSha256, OfficialText text) {
        return changesOne(
                tx,
                STORE_TEXT,
                statement -> {
                    statement.setBytes(1, text.sha256());
                    statement.setInt(2, text.pageCount());
                    statement.setObject(3, text.object());
                    statement.setObject(4, id.value());
                    statement.setBytes(5, fileSha256);
                });
    }

    /**
     * Makes room for a new approved version with the same first year. This comes before {@link
     * #approve}, because the database never holds two of them.
     */
    public Optional<SourceVersionId> replace(Tx tx, SourceId source, int fromYear) {
        return tx.one(
                REPLACE,
                statement -> {
                    statement.setObject(1, source.value());
                    statement.setInt(2, fromYear);
                },
                row -> new SourceVersionId(row.getObject("id", UUID.class)));
    }

    /** False when the version is no DRAFT. */
    public boolean approve(Tx tx, SourceVersionId id, byte[] signature) {
        return changesOne(
                tx,
                APPROVE,
                statement -> {
                    statement.setBytes(1, signature);
                    statement.setObject(2, id.value());
                });
    }

    /** False when the version is a DRAFT or is already withdrawn. */
    public boolean withdraw(Tx tx, SourceVersionId id) {
        return changesOne(tx, WITHDRAW, idOf(id.value()));
    }

    private static boolean changesOne(Tx tx, String sql, Binder binder) {
        return tx.update(sql, binder) == 1;
    }

    private static Binder idOf(UUID id) {
        return statement -> statement.setObject(1, id);
    }
}
