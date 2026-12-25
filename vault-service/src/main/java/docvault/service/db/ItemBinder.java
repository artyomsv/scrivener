package docvault.service.db;

import java.sql.PreparedStatement;
import java.sql.SQLException;

/** The same as {@link Binder}, for one item of a batch. */
@FunctionalInterface
public interface ItemBinder<T> {

    void bind(PreparedStatement statement, T item) throws SQLException;
}
