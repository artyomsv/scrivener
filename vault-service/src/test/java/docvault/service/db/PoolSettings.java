package docvault.service.db;

import docvault.service.db.TestDatabase.Role;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;

/** The configuration of both pools, with the passwords in a temporary folder. */
public final class PoolSettings implements QuarkusTestResourceLifecycleManager {

    private Path folder;

    /** For the shared database with all migrations. */
    @Override
    public Map<String, String> start() {
        MigratedDatabase.prepare();
        return forDatabase(TestDatabase.shared());
    }

    Map<String, String> forDatabase(TestDatabase database) {
        Map<String, String> settings = new HashMap<>();
        try {
            folder = Files.createTempDirectory("CANARY-db-");
            for (Role role : List.of(Role.APP, Role.WORKER)) {
                Properties properties = database.properties(role);
                Path password = folder.resolve(role.name());
                Files.writeString(password, properties.getProperty("password") + "\n");
                String group = "docvault.db." + role.name().toLowerCase(Locale.ROOT);
                settings.put(group + ".url", database.url());
                settings.put(group + ".ca", properties.getProperty("sslrootcert"));
                settings.put(group + ".password-file", password.toString());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return settings;
    }

    @Override
    public void stop() {
        if (folder == null) {
            return;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
