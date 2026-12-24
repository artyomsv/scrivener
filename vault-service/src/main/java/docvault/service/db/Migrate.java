package docvault.service.db;

import docvault.service.log.CodeField;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * The command "migrate" (docs/spec/02, section 15). It brings the database to the schema of this
 * build as docvault_migrate and ends. The running service never uses this class or its password.
 */
public final class Migrate {

    static final String URL = "DOCVAULT_DB_MIGRATE_URL";
    static final String CA = "DOCVAULT_DB_MIGRATE_CA";
    static final String PASSWORD_FILE = "DOCVAULT_DB_MIGRATE_PASSWORD_FILE";

    /** Host, port and name only. A parameter could turn off TLS or the check of the certificate. */
    private static final Pattern ADDRESS =
            Pattern.compile("jdbc:postgresql://[A-Za-z0-9.-]+(?::[0-9]{1,5})?/[A-Za-z0-9_-]+");

    private Migrate() {}

    /** Gives the exit code: 0 when the schema is the one of this build or a newer one. */
    public static int run(Map<String, String> environment) {
        String url = environment.getOrDefault(URL, "");
        if (!ADDRESS.matcher(url).matches()) {
            return failed(MigrateFault.MIGRATE_URL_NOT_VALID, null);
        }
        Path ca = Path.of(environment.getOrDefault(CA, ""));
        if (!Files.isRegularFile(ca)) {
            return failed(MigrateFault.MIGRATE_CA_MISSING, null);
        }
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setUrl(url);
        source.setUser("docvault_migrate");
        source.setSslMode("verify-full");
        source.setSslRootCert(ca.toString());
        source.setLogServerErrorDetail(false);
        try {
            Path file = Path.of(environment.getOrDefault(PASSWORD_FILE, ""));
            source.setPassword(Files.readString(file).strip());
        } catch (IOException e) {
            return failed(MigrateFault.MIGRATE_PASSWORD_MISSING, e);
        }
        return migrate(source);
    }

    private static int migrate(DataSource source) {
        try {
            source.getConnection().close();
        } catch (SQLException e) {
            return failed(MigrateFault.DATABASE_REFUSED, e);
        }
        try {
            int count = flyway(source).migrate().migrationsExecuted;
            SafeLog.info(LogEvent.MIGRATE_ENDED, new NumberField(NumberField.Name.COUNT, count));
            return 0;
        } catch (RuntimeException e) {
            return failed(MigrateFault.MIGRATION_FAILED, e);
        }
    }

    /** Flyway reads no file with settings and no variable, so these are all its settings. */
    private static Flyway flyway(DataSource source) {
        return Flyway.configure(Migrate.class.getClassLoader())
                .loggers(NoFlywayLog.class.getName())
                .dataSource(source)
                .defaultSchema("ops")
                .table("flyway_schema_history")
                .locations("classpath:db/migration")
                .failOnMissingLocations(true)
                .validateMigrationNaming(true)
                .placeholderReplacement(false)
                .baselineOnMigrate(false)
                .outOfOrder(false)
                .cleanDisabled(true)
                .load();
    }

    /** Writes the code and the class of the cause, never its message, which names the server. */
    private static int failed(MigrateFault fault, Exception cause) {
        SafeLog.error(
                LogEvent.MIGRATE_FAILED, cause, new CodeField(CodeField.Name.FAILURE_CODE, fault));
        return 1;
    }
}
