package docvault.service.db;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

/** The shared database with all migrations of this build. {@link TestSql} asks it. */
final class MigratedDatabase {

    private static final int EXIT_CODE = migrate();

    private MigratedDatabase() {}

    /** A test class calls it before its first statement. The migrations run only once. */
    static void prepare() {
        if (EXIT_CODE != 0) {
            throw new IllegalStateException("The migrations failed. The reason is in the output");
        }
    }

    /** What compose.yml gives to the command "migrate". */
    static Map<String, String> environment(TestDatabase database, Path passwordFile)
            throws IOException {
        Properties properties = database.properties(TestDatabase.Role.MIGRATE);
        Files.writeString(passwordFile, properties.getProperty("password") + "\n");
        return Map.of(
                Migrate.URL, database.url(),
                Migrate.CA, properties.getProperty("sslrootcert"),
                Migrate.PASSWORD_FILE, passwordFile.toString());
    }

    private static int migrate() {
        try {
            Path passwordFile = Files.createTempFile("TEST-password", "");
            try {
                return Migrate.run(environment(TestDatabase.shared(), passwordFile));
            } finally {
                Files.delete(passwordFile);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
