package docvault.service.corpus.dao;

import docvault.service.corpus.CorpusRelease;
import docvault.service.corpus.CorpusReleaseId;
import docvault.service.corpus.SourceVersionId;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The table corpus.corpus_release (docs/spec/02, section 5). A release never changes. */
@Singleton
public class CorpusReleaseDao {

    /** PostgreSQL compares two IDs as unsigned bytes, as the signature needs it. */
    private static final String ADD =
            """
            INSERT INTO corpus.corpus_release (id, number, version_ids, bundle_object,
                   bundle_sha256, signature)
            VALUES (?, ?, ARRAY(SELECT v FROM unnest(?) AS v ORDER BY v), ?, ?, ?)
            """;

    private static final String SELECT =
            """
            SELECT id, number, version_ids, bundle_object, bundle_sha256, signature, created_at
              FROM corpus.corpus_release
            """;

    private static final String ONE = SELECT + " WHERE id = ?";

    private static final String NEWEST = SELECT + " ORDER BY number DESC LIMIT 1";

    /**
     * Adds a release. The database gives its time.
     *
     * @param number the number of the newest release and one, because the signature holds it
     * @param versionIds in any order
     */
    public void add(
            Tx tx,
            CorpusReleaseId id,
            int number,
            List<SourceVersionId> versionIds,
            UUID bundleObject,
            byte[] bundleSha256,
            byte[] signature) {
        UUID[] versions = versionIds.stream().map(SourceVersionId::value).toArray(UUID[]::new);
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, id.value());
                    statement.setInt(2, number);
                    statement.setArray(
                            3, statement.getConnection().createArrayOf("uuid", versions));
                    statement.setObject(4, bundleObject);
                    statement.setBytes(5, bundleSha256);
                    statement.setBytes(6, signature);
                });
    }

    public Optional<CorpusRelease> one(Tx tx, CorpusReleaseId id) {
        return tx.one(ONE, statement -> statement.setObject(1, id.value()), CorpusReleaseDao::read);
    }

    /** Empty until the first approval. */
    public Optional<CorpusRelease> newest(Tx tx) {
        return tx.one(NEWEST, Binder.NONE, CorpusReleaseDao::read);
    }

    private static CorpusRelease read(ResultSet row) throws SQLException {
        UUID[] versions = (UUID[]) row.getArray("version_ids").getArray();
        return new CorpusRelease(
                new CorpusReleaseId(row.getObject("id", UUID.class)),
                row.getInt("number"),
                Arrays.stream(versions).map(SourceVersionId::new).toList(),
                row.getObject("bundle_object", UUID.class),
                row.getBytes("bundle_sha256"),
                row.getBytes("signature"),
                row.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
