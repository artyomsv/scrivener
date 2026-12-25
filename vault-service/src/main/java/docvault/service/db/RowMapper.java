package docvault.service.db;

import java.sql.ResultSet;
import java.sql.SQLException;

/** Makes a record from the current row. It does not move to another row. */
@FunctionalInterface
public interface RowMapper<T> {

    T map(ResultSet row) throws SQLException;
}
