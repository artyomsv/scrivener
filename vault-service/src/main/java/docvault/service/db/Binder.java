package docvault.service.db;

import java.sql.PreparedStatement;
import java.sql.SQLException;

/** Gives a value to each "?" of a statement. */
@FunctionalInterface
public interface Binder {

    /** For a statement without a "?". */
    Binder NONE = statement -> {};

    void bind(PreparedStatement statement) throws SQLException;
}
