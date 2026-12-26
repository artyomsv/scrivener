package docvault.service.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;
import org.postgresql.Driver;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.ExecConfig;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

/**
 * An empty PostgreSQL with TLS and the roles of deploy/postgres/01-roles.sh, the same script as in
 * every stage. A test connects with one of the five roles. The superuser only runs the script.
 */
public final class TestDatabase implements AutoCloseable {
    /** The five roles. The script reads the password of a role from the file "db_" + role. */
    public enum Role {
        MIGRATE("migrate"),
        APP("app"),
        WORKER("worker"),
        LOGCLEAN("logclean"),
        BACKUP("backup");

        private final String text;

        Role(String text) {
            this.text = text;
        }

        public String login() {
            return "docvault_" + text;
        }

        String file() {
            return "/run/secrets/db_" + text;
        }
    }

    static final String SOCKET = "/var/run/postgresql";

    private static final String NAME = "docvault";
    private static final String SCRIPTS = "/docvault/";
    private static final String SCRIPT = SCRIPTS + "01-roles.sh";
    private static final String CERTIFICATE = "/run/tls/server.crt";
    private static final int PORT = 5432;

    /**
     * The local socket checks no password, as in the original image. The network always does. The
     * server logs each statement, so a test can see if the script hides the passwords.
     */
    private static final String START =
            """
            set -eu
            mkdir -p /run/tls
            cd /run/tls
            openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 1 \
              -subj /CN=TEST-localhost -addext subjectAltName=DNS:localhost \
              -keyout server.key -out server.crt
            printf '%s\\n' 'local all all trust' 'hostssl all all all scram-sha-256' > pg_hba.conf
            chown postgres server.key
            exec docker-entrypoint.sh postgres -c ssl=on -c ssl_cert_file=/run/tls/server.crt \
              -c ssl_key_file=/run/tls/server.key -c hba_file=/run/tls/pg_hba.conf \
              -c log_statement=all -c autovacuum=off
            """;

    private final Map<Role, String> passwords = new EnumMap<>(Role.class);
    private final String superuserPassword = newPassword();
    private final GenericContainer<?> container;
    private final Path certificate;
    private final ExecResult firstRun;

    private TestDatabase() throws IOException, InterruptedException {
        container = new GenericContainer<>(DockerImageName.parse(image("postgres")));
        container.withEnv("POSTGRES_DB", NAME);
        container.withEnv("POSTGRES_PASSWORD", superuserPassword);
        container.withCommand("bash", "-c", START);
        container.withExposedPorts(PORT);
        for (String name : new String[] {"01-roles.sh", "passwords.sh"}) {
            String script = Files.readString(Path.of("../deploy/postgres", name));
            container.withCopyToContainer(Transferable.of(script, 0755), SCRIPTS + name);
        }
        for (Role role : Role.values()) {
            passwords.put(role, newPassword());
            container.withCopyToContainer(Transferable.of(password(role), 0600), role.file());
        }
        // The image starts the server twice: once to make the database, then for the network.
        container.waitingFor(
                Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2));
        container.start();

        certificate = Files.createTempFile("TEST-certificate", ".crt");
        container.copyFileFromContainer(CERTIFICATE, certificate.toString());
        firstRun = runRoleScript("localhost");
        if (firstRun.getExitCode() != 0) {
            throw new IllegalStateException("01-roles.sh failed: " + firstRun.getStderr());
        }
    }

    /** A new database for a test that changes the roles. Other tests use {@link #shared()}. */
    static TestDatabase start() {
        try {
            return new TestDatabase();
        } catch (IOException e) {
            throw new IllegalStateException("The test database did not start", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The test database did not start", e);
        }
    }

    /** The one database of all tests of this module. Testcontainers removes it at the end. */
    public static TestDatabase shared() {
        return Shared.DATABASE;
    }

    public String url() {
        return "jdbc:postgresql://"
                + container.getHost()
                + ":"
                + container.getMappedPort(PORT)
                + "/"
                + NAME;
    }

    /** The only way to connect: with TLS, a checked certificate and a password. */
    public Properties properties(Role role) {
        Properties properties = new Properties();
        properties.setProperty("user", role.login());
        properties.setProperty("password", password(role));
        properties.setProperty("sslmode", "verify-full");
        properties.setProperty("sslrootcert", certificate.toString());
        properties.setProperty("logServerErrorDetail", "false");
        return properties;
    }

    public Connection connect(Role role) throws SQLException {
        return connect(properties(role));
    }

    /** DriverManager only finds the driver for the class loader that asks first, maybe Quarkus. */
    Connection connect(Properties properties) throws SQLException {
        return new Driver().connect(url(), properties);
    }

    String password(Role role) {
        return passwords.get(role);
    }

    ExecResult firstRun() {
        return firstRun;
    }

    /** Runs the script again. The host "localhost" uses TLS, {@link #SOCKET} the local socket. */
    ExecResult runRoleScript(String host) throws IOException, InterruptedException {
        Map<String, String> environment =
                Map.of(
                        "PGHOST", host,
                        "PGUSER", "postgres",
                        "PGPASSWORD", superuserPassword,
                        "PGDATABASE", NAME,
                        "PGSSLMODE", "verify-full",
                        "PGSSLROOTCERT", CERTIFICATE);
        return container.execInContainer(
                ExecConfig.builder().envVars(environment).command(new String[] {SCRIPT}).build());
    }

    /** Puts another password into the file of the role. The script must bring it to the server. */
    void writePasswordFile(Role role, String password) {
        container.copyFileToContainer(Transferable.of(password, 0600), role.file());
        passwords.put(role, password);
    }

    /** For checks of the catalogue, planted faults and clean-up. No test of a right may use it. */
    String asSuperuser(String sql) throws IOException, InterruptedException {
        ExecResult result =
                container.execInContainer(
                        "psql",
                        "-XAtq",
                        "-v",
                        "ON_ERROR_STOP=1",
                        "-U",
                        "postgres",
                        "-d",
                        NAME,
                        "-c",
                        sql);
        if (result.getExitCode() != 0) {
            throw new IllegalStateException(result.getStderr());
        }
        return result.getStdout().strip();
    }

    /** A program inside the container. The local socket checks no password. */
    ExecResult inside(String... command) throws IOException, InterruptedException {
        return container.execInContainer(command);
    }

    void copyInside(String text, String path) {
        container.copyFileToContainer(Transferable.of(text), path);
    }

    String log() {
        return container.getLogs();
    }

    @Override
    public void close() throws IOException {
        container.stop();
        Files.deleteIfExists(certificate);
    }

    static String newPassword() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return "TEST-" + HexFormat.of().formatHex(bytes);
    }

    /** The image with its digest from deploy/images.lock. */
    public static String image(String name) throws IOException {
        return Files.readAllLines(Path.of("../deploy/images.lock")).stream()
                .map(line -> line.split(" ", -1))
                .filter(parts -> parts[0].equals(name))
                .map(parts -> parts[2])
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(name + " is not in images.lock"));
    }

    private static final class Shared {
        private static final TestDatabase DATABASE = start();
    }
}
