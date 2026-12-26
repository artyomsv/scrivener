package docvault.service.db;

import docvault.service.ops.BuiltService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * An own database with all migrations, for a test in another package. A built service needs it when
 * it must work, because a service of another test can hold the lock of the shared one.
 */
public final class OwnDatabase implements AutoCloseable {

    private final TestDatabase database = TestDatabase.start();
    private final PoolSettings settings = new PoolSettings();
    private final Map<String, String> pools = settings.forDatabase(database);

    public OwnDatabase() throws IOException, InterruptedException {
        Path password = Files.createTempFile("TEST-password", "");
        try (BuiltService command =
                BuiltService.start(MigratedDatabase.environment(database, password), "migrate")) {
            if (command.exitCode() != 0) {
                throw new IllegalStateException("The migrations failed: " + command.allOutput());
            }
        } finally {
            Files.delete(password);
        }
    }

    /** The settings of both pools. */
    public Map<String, String> pools() {
        return pools;
    }

    @Override
    public void close() throws IOException {
        settings.stop();
        database.close();
    }
}
