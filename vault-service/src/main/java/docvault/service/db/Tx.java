package docvault.service.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One open transaction (docs/spec/02, section 4). Only {@link Sql} makes one. The SQL is a constant
 * of the DAO, and each value comes through a binder.
 */
public final class Tx {

    private final Connection connection;

    Tx(Connection connection) {
        this.connection = connection;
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
