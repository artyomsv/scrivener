package docvault.service.db;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;

/** A pool whose first connection has another commit. The next ones have their own. */
final class FailingCommit {

    interface Commit {
        void of(Connection real) throws SQLException;
    }

    private FailingCommit() {}

    static DataSource of(DataSource pool, Commit commit) {
        AtomicBoolean isUsed = new AtomicBoolean();
        return changed(
                DataSource.class,
                pool,
                "getConnection",
                () -> {
                    Connection connection = pool.getConnection();
                    return isUsed.getAndSet(true) ? connection : with(connection, commit);
                });
    }

    private static Connection with(Connection connection, Commit commit) {
        return changed(
                Connection.class,
                connection,
                "commit",
                () -> {
                    commit.of(connection);
                    return null;
                });
    }

    /** The real object with another answer of one method. */
    private static <T> T changed(Class<T> type, T real, String method, Callable<Object> answer) {
        InvocationHandler handler =
                (proxy, called, values) -> {
                    if (called.getName().equals(method)) {
                        return answer.call();
                    }
                    try {
                        return called.invoke(real, values);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                };
        return type.cast(
                Proxy.newProxyInstance(
                        FailingCommit.class.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
