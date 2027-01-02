package docvault.service.db;

import io.agroal.api.AgroalDataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import javax.sql.DataSource;

/**
 * {@link Sql} over the shared database. Each pool has one connection, so a user always gets the
 * connection of the last one. A test with threads asks for more.
 */
public final class OneConnection implements AutoCloseable {

    private record Login(String url, Path ca, Path passwordFile) implements PoolsConfig.Login {}

    private final PoolSettings settings;
    private final AgroalDataSource app;
    private final AgroalDataSource worker;

    /** Each try of a transaction takes a connection, so a repeated one counts twice. */
    private final AtomicInteger tries = new AtomicInteger();

    private final DataSource counted;

    /** Null when the next commit is as always. */
    private final AtomicReference<FailingCommit.Commit> nextCommit = new AtomicReference<>();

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
        counted =
                FailingCommit.changed(
                        DataSource.class,
                        app,
                        "getConnection",
                        () -> {
                            tries.incrementAndGet();
                            return app.getConnection();
                        });
        worker = Pools.pool(login(values, "worker"), "docvault_worker", connections);
    }

    /** To another database of the same server. */
    static OneConnection to(String database) {
        PoolSettings settings = new PoolSettings();
        Map<String, String> values = settings.start();
        for (String role : List.of("app", "worker")) {
            values.computeIfPresent(
                    "docvault.db." + role + ".url",
                    (_, url) -> url.substring(0, url.lastIndexOf('/') + 1) + database);
        }
        return new OneConnection(settings, values, 1);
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
        return of(user, ChangeSink.NONE);
    }

    /** The same, and this one hears of each change. */
    public Sql of(SignedInUser user, ChangeSink changes) {
        return new Sql(this::nextApp, () -> worker, user, changes);
    }

    /** Each transaction of the app takes its connection from this pool. */
    Sql through(UnaryOperator<DataSource> around) {
        return new Sql(() -> around.apply(app), () -> worker, () -> "", ChangeSink.NONE);
    }

    /** The next transaction of the app does its work and then fails with this SQLSTATE. */
    public void failNextCommit(String state) {
        nextCommit.set(real -> {
            throw new SQLException("TEST-fault", state);
        });
    }

    /** The next transaction of the app is committed, and its thread does this before it goes on. */
    public void afterNextCommit(Runnable work) {
        nextCommit.set(real -> {
            real.commit();
            work.run();
        });
    }

    /** How many transactions of the app began, with each repeated one. */
    public int tries() {
        return tries.get();
    }

    private DataSource nextApp() {
        FailingCommit.Commit commit = nextCommit.getAndSet(null);
        return commit == null ? counted : FailingCommit.of(counted, commit);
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
