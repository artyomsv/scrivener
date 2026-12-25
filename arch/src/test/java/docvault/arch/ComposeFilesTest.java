package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-ARC-22: only this computer reaches the local stack, only sandbox-runner has the Docker socket,
 * and no secret has a default.
 */
class ComposeFilesTest extends ArchitectureTest {

    private static final Pattern FILE = Pattern.compile("deploy/(?:.+/)?[^/]*compose[^/]*\\.ya?ml");

    private static final String RUNNER = "sandbox-runner";

    private static final String LOOPBACK = "127.0.0.1";

    /** The socket itself, or a folder of the host that holds it. */
    private static final Pattern SOCKET =
            Pattern.compile("docker[._]sock|docker_engine|^/(?:var|run|var/run)?/?(?::|$)");

    /** A "$" for the shell in the container is written as "$$". */
    private static final Pattern VARIABLE =
            Pattern.compile("(?<!\\$)(?:\\$\\$)*\\$(?!\\$)(\\{[^}]*}?|\\w*)");

    /** Compose stops with the name of the variable when it is missing or empty. */
    private static final Pattern REQUIRED = Pattern.compile("\\{\\w+:\\?[^}]+}");

    /** Name and value of a variable. */
    private static final Pattern SECRET =
            Pattern.compile(
                    "(?i)[^=]*(?:password|secret|token|credential|_key)=(?!/run/secrets/).*");

    private static final Pattern SECRET_FILE = Pattern.compile("\\./secrets/[a-z0-9_./-]+");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-22",
                ComposeFilesTest::check,
                List.of(
                        service("web", "ports: [\"8443:8443\"]"),
                        service("web", "volumes: [\"/var/run/docker.sock:/var/run/docker.sock\"]"),
                        service(RUNNER, "volumes: [\"/var/run/docker.sock:/run/docker.sock\"]"),
                        service("web", "environment: { TEST: \"${TEST_SECRET:-TEST-word}\" }"),
                        new PlantedFault(
                                "deploy/local/compose.yml",
                                "secrets:\n  test: { file: \"${TEST_FILE:-./secrets/test}\" }\n")),
                List.of());
    }

    private static PlantedFault service(String name, String line) {
        return new PlantedFault("deploy/local/compose.yml", text(name, line));
    }

    private static String text(String name, String line) {
        return "services:\n  " + name + ":\n    " + line + "\n";
    }

    private static List<String> found(String text) {
        String path = "deploy/local/TEST-compose.yml";
        return check(Repository.empty().with(path, text)).stream().map(Finding::text).toList();
    }

    @Test
    void aGoodFileHasNoFault() {
        String good =
                """
                x-hard: &hard
                  user: "${TEST_UID:?run init.sh}"
                services:
                  web:
                    <<: *hard
                    ports:
                      - "127.0.0.1:8443:8443"
                      - { host_ip: 127.0.0.1, published: "8444", target: 8444 }
                    environment:
                      TEST_PASSWORD_FILE: /run/secrets/test
                      TEST_TLS_KEY: /run/secrets/test
                      TEST_EMPTY: ""
                      TEST_ORIGIN: ${TEST_ORIGIN:?set in .env}
                    command: [sh, -c, "exec test $$1 $${TEST:-a}"]
                    volumes: ["test-data:/var/run", "./test.conf:/etc/test.conf:ro"]
                  sandbox-runner:
                    profiles: [sandbox]
                    volumes: ["/var/run/docker.sock:/var/run/docker.sock"]
                secrets:
                  test: { file: ./secrets/tls/test.crt }
                """;

        assertEquals(List.of(), found(good));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ports: [\"8443:8443\"]",
                "ports: [8443]",
                "ports: [\"0.0.0.0:8443:8443\"]",
                "ports: [\"127.0.0.10:8443:8443\"]",
                "ports: [\"[::]:8443:8443\"]",
                "ports: [{ target: 8443, published: \"8443\" }]",
                "ports: [{ host_ip: 0.0.0.0, target: 8443 }]",
                "network_mode: host"
            })
    void aPortForOtherComputersIsFound(String line) {
        assertEquals(List.of("web: a port is not only on 127.0.0.1"), found(text("web", line)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "volumes: [\"/var/run/docker.sock:/tmp/a\"]",
                "volumes: [\"//var/run/docker.sock:/tmp/a\"]",
                "volumes: [{ type: bind, source: /run/docker.sock, target: /tmp/a }]",
                "volumes: [\"//./pipe/docker_engine:/tmp/a\"]",
                "volumes: [\"/var/run:/tmp/a\"]",
                "volumes: [\"/run/:/tmp/a\"]",
                "volumes: [\"/:/tmp/a:ro\"]",
                "volumes: [{ type: bind, source: /, target: /tmp/a }]",
                "environment: { DOCKER_HOST: \"unix:///tmp/docker.sock\" }"
            })
    void theDockerSocketIsFound(String line) {
        assertEquals(List.of("web: the Docker socket"), found(text("web", line)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "environment: { TEST: \"${TEST:-TEST-word}\" }",
                "environment: { TEST: \"${TEST-TEST-word}\" }",
                "environment: { TEST: \"${TEST}\" }",
                "environment: { TEST: \"${TEST?}\" }",
                "environment: { TEST: $TEST }",
                "environment: { TEST: \"$$$TEST\" }"
            })
    void aVariableThatDoesNotStopTheStartIsFound(String line) {
        assertEquals(1, found(text("web", line)).size(), line);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "environment: { TEST_PASSWORD: TEST-word }",
                "environment: [\"TEST_SECRET=TEST-word\"]",
                "environment: { test_token: TEST-word }"
            })
    void aSecretInTheEnvironmentIsFound(String line) {
        assertEquals(1, found(text("web", line)).size(), line);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{ environment: TEST }", "{ content: TEST-word }", "{ file: ./test }"})
    void aSecretThatIsNoSecretFileIsFound(String source) {
        assertEquals(
                List.of("test: a secret is not a file in ./secrets"),
                found("secrets:\n  test: " + source + "\n"));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        for (String path : repository.paths()) {
            if (FILE.matcher(path).matches()) {
                findings.addAll(checkFile(path, repository.code(path)));
            }
        }
        return findings;
    }

    private static List<Finding> checkFile(String path, String code) {
        List<Finding> findings = new ArrayList<>();
        Matcher variable = VARIABLE.matcher(code);
        while (variable.find()) {
            if (!REQUIRED.matcher(variable.group(1)).matches()) {
                String text = "a missing value does not stop the start: " + variable.group();
                findings.add(Finding.at(path, code, variable.start(), text));
            }
        }
        YamlNode file = YamlNode.read(code);
        for (Map.Entry<String, YamlNode> service : file.at("services").entries().entrySet()) {
            String name = service.getKey();
            for (String fault : faultsOf(name, service.getValue())) {
                findings.add(new Finding(path, lineOf(code, name), name + ": " + fault));
            }
        }
        for (Map.Entry<String, YamlNode> secret : file.at("secrets").entries().entrySet()) {
            String name = secret.getKey();
            if (!SECRET_FILE.matcher(secret.getValue().at("file").text()).matches()) {
                String text = name + ": a secret is not a file in ./secrets";
                findings.add(new Finding(path, lineOf(code, name), text));
            }
        }
        return findings;
    }

    private static int lineOf(String code, String name) {
        Matcher key = Pattern.compile("(?m)^ +" + Pattern.quote(name) + ":").matcher(code);
        return key.find() ? Finding.at("", code, key.start(), "").line() : 1;
    }

    private static List<String> faultsOf(String name, YamlNode service) {
        List<String> faults = new ArrayList<>();
        if (service.has("network_mode", "host")
                || !service.at("ports").parts().stream().allMatch(ComposeFilesTest::isLocal)) {
            faults.add("a port is not only on " + LOOPBACK);
        }
        boolean isRunner = name.equals(RUNNER) && !service.at("profiles").items().isEmpty();
        if (!isRunner && hasSocket(service)) {
            faults.add("the Docker socket");
        }
        if (hasSecretInEnvironment(service.at("environment"))) {
            faults.add("a secret is in the environment and not in a file");
        }
        return faults;
    }

    private static boolean isLocal(YamlNode port) {
        return port.isMap()
                ? port.has("host_ip", LOOPBACK)
                : port.text().startsWith(LOOPBACK + ":");
    }

    private static boolean hasSocket(YamlNode service) {
        Stream<String> volumes =
                service.at("volumes").parts().stream()
                        .map(volume -> volume.isMap() ? volume.at("source").text() : volume.text());
        return Stream.concat(volumes, service.at("environment").allTexts().stream())
                .anyMatch(text -> SOCKET.matcher(text).find());
    }

    /** The path of a file is no secret. */
    private static boolean hasSecretInEnvironment(YamlNode environment) {
        Stream<String> lines =
                environment.isMap()
                        ? environment.entries().entrySet().stream()
                                .map(entry -> entry.getKey() + "=" + entry.getValue().text())
                        : environment.items().stream();
        return lines.anyMatch(line -> SECRET.matcher(line).matches());
    }
}
