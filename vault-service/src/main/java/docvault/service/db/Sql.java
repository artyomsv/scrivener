package docvault.service.db;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.function.Supplier;
import javax.sql.DataSource;

/**
 * Opens every connection of the features (docs/spec/02, section 4). Each block is one transaction,
 * and the user stands inside of it. So a pooled connection cannot keep the last user.
 */
@ApplicationScoped
public class Sql {

    /** The "true" limits the user to this transaction. */
    private static final String SET_USER = "SELECT set_config('docvault.sub', ?, true)";

    /** One for all objects of this class, so that no way around the check exists. */
    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> false);

    private final Supplier<DataSource> app;
    private final Supplier<DataSource> worker;
    private final SignedInUser signedIn;
    private final ChangeSink changes;

    /** The start checks open the pools later, so they are asked for at each block. */
    @Inject
    Sql(Pools pools, SignedInUser signedIn, ChangeSink changes) {
        this(pools::app, pools::worker, signedIn, changes);
    }

    Sql(
            Supplier<DataSource> app,
            Supplier<DataSource> worker,
            SignedInUser signedIn,
            ChangeSink changes) {
        this.app = app;
        this.worker = worker;
        this.signedIn = signedIn;
        this.changes = changes;
    }

    /** Work of the signed-in user. The "sub" comes from the request, never from an argument. */
    public <T> T asUser(Work<T> work) {
        return run(app, checked(signedIn.requireSub()), work);
    }

    /** Work without a request: only for an open vault, an ended session or a deletion task. */
    public <T> T asKnownUser(KnownUser user, Work<T> work) {
        return run(app, checked(user.sub()), work);
    }

    /** Background work: no user, second pool, named columns only. */
    public <T> T asWorker(Work<T> work) {
        return run(worker, null, work);
    }

    private static String checked(String sub) {
        if (sub == null || sub.isBlank()) {
            throw new IllegalStateException("a user without a sub");
        }
        return sub;
    }

    private <T> T run(Supplier<DataSource> pool, String sub, Work<T> work) {
        if (ACTIVE.get()) {
            throw new IllegalStateException("nested transaction");
        }
        ACTIVE.set(true);
        try {
            return withOneRepeat(pool.get(), sub, work);
        } catch (SQLException e) {
            throw SqlFaults.toRefusal(e);
        } finally {
            ACTIVE.remove();
        }
    }

    private <T> T withOneRepeat(DataSource pool, String sub, Work<T> work) throws SQLException {
        try {
            return once(pool, sub, work);
        } catch (SQLException e) {
            if (!SqlFaults.canRepeat(e)) {
                throw e;
            }
        }
        return once(pool, sub, work);
    }

    private <T> T once(DataSource pool, String sub, Work<T> work) throws SQLException {
        try (Connection connection = connect(pool)) {
            connection.setAutoCommit(false);
            try {
                if (sub != null) {
                    setUser(connection, sub);
                }
                Tx tx = new Tx(connection, sub);
                try {
                    T result = work.in(tx);
                    connection.commit();
                    return result;
                } finally {
                    tx.changes().forEach(changes::add);
                }
            } catch (Throwable failure) {
                rollback(connection, failure);
                throw failure;
            }
        } catch (SqlFaultException e) {
            throw e.fault();
        }
    }

    /**
     * The changes go on only now, so a browser that asks finds the new data. A commit can work and
     * still give an error. Then nobody knows the changes, and the browser must read all again.
     */
    private void commit(Connection connection, Tx tx) throws SQLException {
        try {
            connection.commit();
        } catch (SQLException e) {
            if (!SqlFaults.canRepeat(e)) {
                tx.changes().keySet().forEach(changes::lose);
            }
            throw e;
        }
        tx.changes().forEach(changes::add);
    }

    /** The pool gives no SQLSTATE when it waited too long, and any other cause means the same. */
    private static Connection connect(DataSource pool) throws SQLException {
        try {
            return pool.getConnection();
        } catch (SQLException e) {
            throw new SQLException("no connection", SqlFaults.NO_CONNECTION, e);
        }
    }

    /** A lost connection cannot roll back. Then the first failure still says what happened. */
    private static void rollback(Connection connection, Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException e) {
            failure.addSuppressed(e);
        }
    }

    private static void setUser(Connection connection, String sub) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SET_USER)) {
            statement.setString(1, sub);
            statement.execute();
        }
    }
}
