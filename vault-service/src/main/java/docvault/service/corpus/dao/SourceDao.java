package docvault.service.corpus.dao;

import docvault.service.corpus.Source;
import docvault.service.corpus.SourceId;
import docvault.service.db.Binder;
import docvault.service.db.Tx;
import jakarta.inject.Singleton;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The table corpus.source (docs/spec/02, section 5). */
@Singleton
public class SourceDao {

    private static final String ADD =
            """
            INSERT INTO corpus.source (id, publisher, title, url, jurisdiction)
            VALUES (?, ?, ?, ?, ?)
            """;

    private static final String SELECT =
            "SELECT id, publisher, title, url, jurisdiction FROM corpus.source";

    private static final String ONE = SELECT + " WHERE id = ?";

    private static final String ALL = SELECT + " ORDER BY publisher, title, id";

    public void add(Tx tx, Source source) {
        tx.update(
                ADD,
                statement -> {
                    statement.setObject(1, source.id().value());
                    statement.setString(2, source.publisher());
                    statement.setString(3, source.title());
                    statement.setString(4, source.url());
                    statement.setString(5, source.jurisdiction());
                });
    }

    public Optional<Source> one(Tx tx, SourceId id) {
        return tx.one(ONE, statement -> statement.setObject(1, id.value()), SourceDao::read);
    }

    public List<Source> all(Tx tx) {
        return tx.list(ALL, Binder.NONE, SourceDao::read);
    }

    private static Source read(ResultSet row) throws SQLException {
        return new Source(
                new SourceId(row.getObject("id", UUID.class)),
                row.getString("publisher"),
                row.getString("title"),
                row.getString("url"),
                row.getString("jurisdiction"));
    }
}
