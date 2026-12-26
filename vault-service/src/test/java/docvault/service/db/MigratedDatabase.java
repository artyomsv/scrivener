package docvault.service.db;

import docvault.service.ops.BuiltService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;

/** The shared database with all migrations of this build. {@link TestSql} asks it. */
final class MigratedDatabase {

    /** Empty when the migrations ended well, else the output of the command. */
    private static final String FAULT = migrate();

    private MigratedDatabase() {}

    /** A test class calls it before its first statement. The migrations run only once. */
    static void prepare() {
        if (!FAULT.isEmpty()) {
            throw new IllegalStateException("The migrations failed: " + FAULT);
        }
    }

    /** A question to the database. */
    interface Question<T> {
        T ask() throws SQLException;
    }

    /**
     * The answer while a planted fault is in the database. The second statement removes it. For
     * GRANT and REVOKE use {@link TableRights}: it also keeps a right that was there before.
     */
    static <T> T whileChanged(String change, String undo, Question<T> question)
            throws SQLException {
        TestSql.run(TestDatabase.Role.MIGRATE, change);
        try {
            return question.ask();
        } finally {
            TestSql.run(TestDatabase.Role.MIGRATE, undo);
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

    /** As an own process, because Flyway finds no class of ours inside a test of Quarkus. */
    private static String migrate() {
        try {
            Path passwordFile = Files.createTempFile("TEST-password", "");
            try {
                return fault(environment(TestDatabase.shared(), passwordFile));
            } finally {
                Files.delete(passwordFile);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The migrations did not end", e);
        }
    }

    private static String fault(Map<String, String> environment)
            throws IOException, InterruptedException {
        try (BuiltService service = BuiltService.start(environment, "migrate")) {
            return service.exitCode() == 0 ? "" : service.allOutput();
        }
    }
}
