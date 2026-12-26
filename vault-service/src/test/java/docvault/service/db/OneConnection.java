package docvault.service.db;

import io.agroal.api.AgroalDataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

/**
 * {@link Sql} over the shared database. Each pool has one connection, so a user always gets the
 * connection of the last one. A test with threads asks for more.
 */
public final class OneConnection implements AutoCloseable {

    private record Login(String url, Path ca, Path passwordFile) implements PoolsConfig.Login {}

    private final PoolSettings settings;
    private final AgroalDataSource app;
    private final AgroalDataSource worker;

    public OneConnection() {
        this(1);
    }

    /** For uses that run at the same time. */
    public OneConnection(int connections) {
        this(new PoolSettings(), connections);
    }

    private OneConnection(PoolSettings settings, int connections) {
        this(settings, settings.start(), connections);
    }

    /** For a second process, with the values that {@link PoolSettings} gave to the first one. */
    public OneConnection(Map<String, String> values, int connections) {
        this(new PoolSettings(), values, connections);
    }

    private OneConnection(PoolSettings settings, Map<String, String> values, int connections) {
        this.settings = settings;
        app = Pools.pool(login(values, "app"), "docvault_app", connections);
        worker = Pools.pool(login(values, "worker"), "docvault_worker", connections);
    }

    private static Login login(Map<String, String> values, String name) {
        String group = "docvault.db." + name;
        return new Login(
                values.get(group + ".url"),
                Path.of(values.get(group + ".ca")),
                Path.of(values.get(group + ".password-file")));
    }

    /** For a request with this login. */
    public Sql of(SignedInUser user) {
        return new Sql(() -> app, () -> worker, user);
    }

    public <T> T asUser(String sub, Work<T> work) {
        return of(() -> sub).asUser(work);
    }

    /** The first value of a statement on the same connection, but outside of each block. */
    String askWithoutUser(String sql) throws SQLException {
        try (Connection connection = app.getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        }
    }

    @Override
    public void close() {
        app.close();
        worker.close();
        settings.stop();
    }
}
