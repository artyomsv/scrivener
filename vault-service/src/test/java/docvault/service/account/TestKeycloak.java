package docvault.service.account;

import docvault.service.db.TestDatabase;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

/**
 * The real Keycloak with the realm template, in the place of the TestIssuer. Four things differ: a
 * token lives only some seconds, a login is fresh only for some seconds, the service waits less
 * long for an answer, and there are people, who already have their second factor. How a person sets
 * it up is a case of ci/test-keycloak-realm.sh and of LoginTest in stack-tests.
 */
public final class TestKeycloak implements QuarkusTestResourceLifecycleManager {

    /** The template has 5 minutes. */
    static final Duration TOKEN_LIFE = Duration.ofSeconds(5);

    /** L06 is 5 minutes. */
    static final Duration FRESH = Duration.ofSeconds(12);

    static final String PASSWORD = "test.keycloak.password";
    static final String KEY = "test.keycloak.key";

    /** The secret of {@link KeycloakAdmin}. No stage has this client. */
    static final String ADMIN = "test.keycloak.admin";

    /** The test gets a switch in the field with this name. It takes one of the five words below. */
    static final String SWITCH = "wayToKeycloak";

    static final String OPEN = "open";
    static final String CLOSED = "closed";

    /** Another server answers with 404, as the entrance of a cluster without a Keycloak does. */
    static final String WRONG = "wrong";

    /** Somebody takes the connection and then says nothing. */
    static final String SILENT = "silent";

    /** The connections of before end at their next request. New ones are well. */
    static final String KEPT_ENDS = "kept ends";

    /** This person has no second factor yet. */
    static final String NEW_PERSON = "TEST-new";

    /** Each test has its own person, because Keycloak takes a one-time code only once. */
    private static final int PEOPLE = 48;

    private static final Path TEMPLATES = Path.of("../deploy/keycloak");
    private static final String LIFE = "\"accessTokenLifespan\": 300,";
    private static final int PORT = 8443;

    private static final String START =
            """
            set -eu
            cd /opt/keycloak/data
            mkdir -p import password-blacklists
            cp /docvault/realm-docvault.json import/
            cp /docvault/refused-passwords.txt password-blacklists/
            exec /opt/keycloak/bin/kc.sh start --import-realm
            """;

    private final TestCertificate certificate = new TestCertificate();
    private final String password = "CANARY-password-" + UUID.randomUUID();
    private final String key = "CANARY-key-" + UUID.randomUUID();
    private final String admin = "CANARY-admin-" + UUID.randomUUID();
    private GenericContainer<?> container;
    private Door door;
    private int wrongTarget;
    private ServerSocket silent;

    @Override
    public Map<String, String> start() {
        Map<String, String> settings = new HashMap<>(certificate.start());
        try {
            container = container(settings);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        container.start();
        door = new Door(container.getMappedPort(PORT));
        // The TestIssuer has the same certificate, but not this realm.
        wrongTarget = URI.create(settings.get("docvault.login.url")).getPort();
        silent = silentPort();
        settings.put("docvault.login.url", "https://localhost:" + door.port() + "/realms/docvault");
        // The service has 10 seconds, and MeTest looks at that value.
        settings.put("quarkus.tls.login.handshake-timeout", "3S");
        settings.put("docvault.checks.fresh-login", FRESH.toString());
        settings.put(PASSWORD, password);
        settings.put(KEY, key);
        settings.put(ADMIN, admin);
        return settings;
    }

    @Override
    public void inject(TestInjector fields) {
        Consumer<String> way = this::turn;
        fields.injectIntoFields(way, field -> field.getName().equals(SWITCH));
    }

    private void turn(String way) {
        switch (way) {
            case OPEN -> door.leadTo(container.getMappedPort(PORT));
            case CLOSED -> door.close();
            case WRONG -> door.leadTo(wrongTarget);
            case KEPT_ENDS -> door.endTheKeptOnes();
            case SILENT -> door.leadTo(silent.getLocalPort());
            default -> throw new IllegalArgumentException(way);
        }
    }

    /** The system takes the connections, but nobody reads from them. */
    private static ServerSocket silentPort() {
        try {
            // nosemgrep: unencrypted-socket it never sends a byte
            return new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void stop() {
        if (door != null) {
            door.close();
        }
        if (silent != null) {
            Door.end(silent);
        }
        if (container != null) {
            container.stop();
        }
        certificate.stop();
    }

    /** Keycloak has the certificate of the app, which is also for "localhost". */
    private GenericContainer<?> container(Map<String, String> settings) throws IOException {
        GenericContainer<?> keycloak =
                new GenericContainer<>(DockerImageName.parse(TestDatabase.image("keycloak")));
        Map<String, String> files =
                Map.of(
                        "tls.crt", read(settings, "docvault.tls.certificate"),
                        "tls.key", read(settings, "docvault.tls.key"),
                        "refused-passwords.txt",
                                Files.readString(TEMPLATES.resolve("refused-passwords.txt")),
                        "realm-docvault.json", realm(settings));
        files.forEach((name, text) ->
                keycloak.withCopyToContainer(Transferable.of(text, 0644), "/docvault/" + name));
        return keycloak.withEnv("KC_DB", "dev-file")
                .withEnv("KC_CACHE", "local")
                .withEnv("KC_HOSTNAME_STRICT", "false")
                .withEnv("KC_BOOTSTRAP_ADMIN_CLIENT_ID", KeycloakAdmin.CLIENT)
                .withEnv("KC_BOOTSTRAP_ADMIN_CLIENT_SECRET", admin)
                .withEnv("KC_HTTPS_CERTIFICATE_FILE", "/docvault/tls.crt")
                .withEnv("KC_HTTPS_CERTIFICATE_KEY_FILE", "/docvault/tls.key")
                .withEnv("JAVA_OPTS_KC_HEAP", "-Xms64m -Xmx768m")
                .withCreateContainerCmdModifier(
                        command -> command.withEntrypoint("bash", "-c", START))
                .withExposedPorts(PORT)
                .waitingFor(
                        Wait.forHttps("/realms/docvault")
                                .forPort(PORT)
                                .allowInsecure()
                                .withStartupTimeout(Duration.ofMinutes(3)));
    }

    private static String read(Map<String, String> settings, String name) throws IOException {
        return Files.readString(Path.of(settings.get(name)));
    }

    /** The script keycloak-realm.sh fills the template in the stages, and has its own test. */
    private String realm(Map<String, String> settings) throws IOException {
        String template = Files.readString(TEMPLATES.resolve("realm-docvault.json"));
        if (!template.contains(LIFE)) {
            throw new IllegalStateException("The realm template has another life of a token");
        }
        String people =
                IntStream.rangeClosed(1, PEOPLE)
                        .mapToObj(number -> person("TEST-user-" + number, ""))
                        .collect(Collectors.joining(","));
        String changed =
                "\"accessTokenLifespan\": %d, \"users\": [%s, %s, %s],"
                        .formatted(
                                TOKEN_LIFE.toSeconds(),
                                people,
                                person("TEST-editor", "\"corpus-editor\""),
                                person(NEW_PERSON, "", ""));
        return template.replace(LIFE, changed)
                .replace("@PUBLIC_HOST_PORT@", "localhost:8443")
                .replace("@BRAND_NAME@", "TEST-app")
                .replace("@OIDC_WEB@", read(settings, "docvault.login.secret-file"))
                .replace("@OIDC_RUNNER@", UUID.randomUUID().toString())
                .replace("@OIDC_ACCOUNTS@", read(settings, "docvault.accounts.secret-file"));
    }

    private String person(String name, String roles) {
        String secondFactor =
                """
                , {
                  "type": "otp",
                  "secretData": "{\\"value\\": \\"%s\\"}",
                  "credentialData":
                    "{\\"subType\\": \\"totp\\", \\"digits\\": 6, \\"counter\\": 0, \\"period\\": 30, \\"algorithm\\": \\"HmacSHA1\\"}"
                }
                """
                        .formatted(key);
        return person(name, roles, secondFactor);
    }

    private String person(String name, String roles, String secondFactor) {
        return """
        {
          "username": "%s",
          "enabled": true,
          "realmRoles": [%s],
          "credentials": [{ "type": "password", "value": "%s" }%s]
        }
        """
                .formatted(name, roles, password, secondFactor);
    }
}
