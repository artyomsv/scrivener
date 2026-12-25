package docvault.service.db;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * The instance lock (docs/spec/09, section 13): an advisory lock of PostgreSQL on one own
 * connection. The server frees it when this connection ends, also after a crash. Only one thread at
 * a time may call it.
 */
@Singleton
public class InstanceLock {

    /** What the server says about the lock. */
    public enum Answer {
        HELD,
        OTHER_INSTANCE,
        NO_ANSWER
    }

    /** The word "docvault" as a number. Each instance on this database asks for the same one. */
    static final long KEY = 0x646f_6376_6175_6c74L;

    private static final int WAIT_SECONDS = 5;

    /**
     * After this time without a sign of life the server gives up the connection of a dead computer.
     * It is longer than the time in which a living instance sees the same break.
     */
    private static final String SERVER_LIMITS =
            "-c tcp_keepalives_idle=10 -c tcp_keepalives_interval=5 -c tcp_keepalives_count=3"
                    + " -c tcp_user_timeout=25000";

    private static final String TAKE = "SELECT pg_try_advisory_lock(?)";

    private final PoolsConfig config;

    /** Null when there is none. */
    private Connection connection;

    @Inject
    InstanceLock(PoolsConfig config) {
        this.config = config;
    }

    /**
     * Takes the lock, or checks that this instance still has it. The server gives the same lock
     * again to the connection that holds it. A broken connection always gives one NO_ANSWER, so the
     * caller sees each break. The next call makes a new connection.
     */
    public Answer ask() {
        try {
            if (connection == null) {
                connection = source().getConnection();
            }
            return take(connection) ? Answer.HELD : Answer.OTHER_INSTANCE;
        } catch (SQLException | IOException | RuntimeException e) {
            // Without a clear answer this instance must not work.
            release();
            return Answer.NO_ANSWER;
        }
    }

    /** Ends the connection, and with it the lock. */
    public void release() {
        Connection old = connection;
        connection = null;
        if (old == null) {
            return;
        }
        try {
            old.close();
        } catch (SQLException e) {
            // It is broken already. The server frees the lock itself.
        }
    }

    private static boolean take(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(TAKE)) {
            statement.setLong(1, KEY);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

    private PGSimpleDataSource source() throws IOException {
        PoolsConfig.Login login = config.worker();
        PGSimpleDataSource source =
                OwnConnection.source(
                        login.url(), "docvault_worker", login.ca(), login.passwordFile());
        source.setConnectTimeout(WAIT_SECONDS);
        source.setLoginTimeout(WAIT_SECONDS);
        source.setSocketTimeout(WAIT_SECONDS);
        source.setOptions(SERVER_LIMITS);
        return source;
    }
}
