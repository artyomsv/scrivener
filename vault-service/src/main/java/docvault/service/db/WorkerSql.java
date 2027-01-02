package docvault.service.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javax.sql.DataSource;

/** {@link Sql} for a command that runs without the service, mostly only with the worker role. */
public final class WorkerSql {

    private static final String APP = "DOCVAULT_DB_APP_";
    private static final String WORKER = "DOCVAULT_DB_WORKER_";

    private WorkerSql() {}

    /**
     * Reads the variables of the service. Empty when one of them is missing or has a wrong form.
     *
     * @param environment the variables of this process
     */
    public static Optional<Sql> of(Map<String, String> environment) {
        return source(environment, WORKER, "docvault_worker")
                .map(worker ->
                        sql(
                                () -> {
                                    throw noUser();
                                },
                                worker));
    }

    /**
     * Also with the application role, for a command that looks into the vault of a {@link
     * KnownUser}. Nobody is signed in there either.
     */
    public static Optional<Sql> withKnownUsers(Map<String, String> environment) {
        Optional<DataSource> app = source(environment, APP, "docvault_app");
        return app.flatMap(users ->
                source(environment, WORKER, "docvault_worker")
                        .map(worker -> sql(() -> users, worker)));
    }

    private static Sql sql(Supplier<DataSource> app, DataSource worker) {
        return new Sql(
                app,
                () -> worker,
                () -> {
                    throw noUser();
                },
                ChangeSink.NONE);
    }

    private static Optional<DataSource> source(
            Map<String, String> environment, String settings, String role) {
        String url = environment.getOrDefault(settings + "URL", "");
        Path ca = Path.of(environment.getOrDefault(settings + "CA", ""));
        Path password = Path.of(environment.getOrDefault(settings + "PASSWORD_FILE", ""));
        if (!DatabaseAddress.isValid(url) || !Files.isRegularFile(ca)) {
            return Optional.empty();
        }
        try {
            return Optional.of(OwnConnection.source(url, role, ca, password));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static IllegalStateException noUser() {
        return new IllegalStateException("a command has no user");
    }
}
