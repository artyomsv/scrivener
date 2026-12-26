package docvault.service.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * One open transaction (docs/spec/02, section 4). Only {@link Sql} makes one. The SQL is a constant
 * of the DAO, and each value comes through a binder.
 */
public final class Tx {

    private final Connection connection;

    /** Null for the worker role, which has no user. */
    private final String sub;

    private final Map<String, List<RecordChange>> changes = new LinkedHashMap<>();

    Tx(Connection connection, String sub) {
        this.connection = connection;
        this.sub = sub;
    }

    /**
     * Tells the browsers of this user about a new, changed or deleted record. They hear it only
     * after the commit. This one is for a kind without a version.
     */
    public void changed(ChangeKind kind, UUID id) {
        note(sub, new RecordChange(kind, id, null));
    }

    /** The same for a kind with a version. */
    public void changed(ChangeKind kind, UUID id, int version) {
        note(sub, new RecordChange(kind, id, version));
    }

    /**
     * The same for the worker role.
     *
     * @param owner the "sub" from the changed row, never from a request
     */
    public void changedOf(String owner, ChangeKind kind, UUID id) {
        note(owner, new RecordChange(kind, id, null));
    }

    private void note(String user, RecordChange change) {
        if (user == null) {
            throw new IllegalStateException("a change without a user");
        }
        changes.computeIfAbsent(user, name -> new ArrayList<>()).add(change);
    }

    /** All changes so far, by the "sub" of their user. */
    Map<String, List<RecordChange>> changes() {
        return changes;
    }

    /** Gives the number of changed rows. */
    public int update(String sql, Binder binder) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new SqlFaultException(e);
        }
    }

    /** For a statement that can find one row at most. A second row is a fault in our code. */
    public <T> Optional<T> one(String sql, Binder binder, RowMapper<T> mapper) {
        List<T> rows = list(sql, binder, mapper);
        if (rows.size() > 1) {
            throw new IllegalStateException("more than one row");
        }
        return rows.stream().findFirst();
    }

    public <T> List<T> list(String sql, Binder binder, RowMapper<T> mapper) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet result = statement.executeQuery()) {
                List<T> rows = new ArrayList<>();
                while (result.next()) {
                    rows.add(mapper.map(result));
                }
                return rows;
            }
        } catch (SQLException e) {
            throw new SqlFaultException(e);
        }
    }

    /** Runs the statement once for each item. Gives the number of all changed rows. */
    public <T> int batch(String sql, List<T> items, ItemBinder<T> binder) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (T item : items) {
                binder.bind(statement, item);
                statement.addBatch();
            }
            int changed = 0;
            for (int rows : statement.executeBatch()) {
                changed += rows;
            }
            return changed;
        } catch (SQLException e) {
            throw new SqlFaultException(e);
        }
    }
}
