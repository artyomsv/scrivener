package docvault.service.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.postgresql.ds.PGSimpleDataSource;

/** {@link Sql} with the worker role, for a command that runs without the service. */
public final class WorkerSql {

    private static final String SETTINGS = "DOCVAULT_DB_WORKER_";

    private WorkerSql() {}

    /**
     * Reads the variables of the service. Empty when one of them is missing or has a wrong form.
     *
     * @param environment the variables of this process
     */
    public static Optional<Sql> of(Map<String, String> environment) {
        String url = environment.getOrDefault(SETTINGS + "URL", "");
        Path ca = Path.of(environment.getOrDefault(SETTINGS + "CA", ""));
        Path password = Path.of(environment.getOrDefault(SETTINGS + "PASSWORD_FILE", ""));
        if (!DatabaseAddress.isValid(url) || !Files.isRegularFile(ca)) {
            return Optional.empty();
        }
        try {
            PGSimpleDataSource source = OwnConnection.source(url, "docvault_worker", ca, password);
            return Optional.of(
                    new Sql(
                            () -> {
                                throw noUser();
                            },
                            () -> source,
                            () -> {
                                throw noUser();
                            },
                            ChangeSink.NONE));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static IllegalStateException noUser() {
        return new IllegalStateException("a command has no user");
    }
}
