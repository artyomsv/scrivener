package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.gateway.StartValues.Source;
import docvault.job.contract.ToolSet;
import java.net.InetAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-GTW-08: a missing, unknown or wrong start value stops the start, and only its name is said. */
@Covers("NFR-23")
class StartValuesTest {

    private Map<String, String> environment;

    @BeforeEach
    void goodValues() throws Exception {
        environment =
                new HashMap<>(
                        Map.of(
                                StartValues.JOB_ORIGIN,
                                "https://vault-service.localhost:8444",
                                StartValues.JOB_CA,
                                TestUnit.shared().certificatePem(),
                                StartValues.LISTEN_SUBNET,
                                "192.0.2.0/24",
                                StartValues.START,
                                "STDIN",
                                StartValues.END_AFTER,
                                "2040",
                                "PATH",
                                "/TEST-path"));
    }

    private void addAi() {
        environment.putAll(
                Map.of(
                        AiStart.ORIGIN, "https://ai.example.invalid",
                        AiStart.PATH, "/1/TEST-id/v1/chat/completions",
                        AiStart.AUTH, "BEARER",
                        AiStart.MODEL, "TEST-maker/TEST-model:1.0",
                        AiStart.TOOLS, "AGENT",
                        AiStart.MAX_OUTPUT_PER_CALL, "4096"));
    }

    @Test
    void theValuesOfAUnitBAreRead() throws Exception {
        assertEquals(Optional.empty(), StartValues.read(environment).ai());

        addAi();

        assertEquals(
                Optional.of(
                        new AiStart(
                                URI.create(
                                        "https://ai.example.invalid/1/TEST-id/v1/chat/completions"),
                                new AiJob("TEST-maker/TEST-model:1.0", ToolSet.AGENT, 4096))),
                StartValues.read(environment).ai());
    }

    /** One name alone makes a unit B. Without the others it does not start. */
    @Test
    void aUnitBNeedsAllItsNames() {
        addAi();
        for (String name : AiStart.NAMES) {
            String value = environment.remove(name);
            assertEquals(name, refused());
            environment.put(name, value);
        }
    }

    @Test
    void goodValuesAreRead() throws Exception {
        StartValues values = StartValues.read(environment);

        assertEquals(URI.create("https://vault-service.localhost:8444"), values.jobOrigin());
        assertEquals(1, values.jobCa().size());
        assertEquals(new Subnet(InetAddress.ofLiteral("192.0.2.0"), 24), values.listenSubnet());
        assertEquals(Source.STDIN, values.source());
        assertEquals(Duration.ofMinutes(34), values.endAfter());

        environment.put(StartValues.START, "FILES");
        assertEquals(Source.FILES, StartValues.read(environment).source());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                StartValues.JOB_ORIGIN,
                StartValues.JOB_CA,
                StartValues.LISTEN_SUBNET,
                StartValues.START,
                StartValues.END_AFTER,
            })
    void aMissingOrEmptyNameStopsTheStart(String name) {
        environment.put(name, " ");
        assertEquals(name, refused());

        environment.remove(name);
        assertEquals(name, refused());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "DOCVAULT_GATEWAY_TEST",
                "DOCVAULT_TEST",
                // This gateway does not count yet, so it refuses a budget that it would ignore.
                "DOCVAULT_GATEWAY_AI_MAX_CALLS",
                "DOCVAULT_GATEWAY_AI_TEST",
            })
    void anUnknownNameStopsTheStart(String name) {
        environment.put(name, "CANARY-value");

        assertEquals(name, refused());
    }

    @ParameterizedTest
    @CsvSource({
        "JOB_ORIGIN, http://vault-service:8444",
        "JOB_ORIGIN, https://vault-service:8444/",
        "JOB_ORIGIN, https://vault-service:8444/path",
        "JOB_ORIGIN, https://vault-service?query",
        "JOB_ORIGIN, https://user@vault-service",
        "JOB_ORIGIN, https://vault..service",
        "JOB_ORIGIN, vault-service",
        "JOB_CA, CANARY-text",
        "LISTEN_SUBNET, 192.0.2.0",
        "LISTEN_SUBNET, 192.0.2.0/33",
        "LISTEN_SUBNET, 192.0.2/24/24",
        "LISTEN_SUBNET, gateway/24",
        "START, stdin",
        "START, ENVIRONMENT",
        "END_AFTER, 0",
        "END_AFTER, -1",
        "END_AFTER, 34m",
        "END_AFTER, 86401",
        "END_AFTER, 99999999999999999999",
        "AI_ORIGIN, http://ai.example.invalid",
        "AI_ORIGIN, https://ai.example.invalid/v1",
        "AI_PATH, v1/chat/completions",
        "AI_PATH, /",
        "AI_PATH, /v1/",
        "AI_PATH, //v1",
        "AI_PATH, /v1/../files",
        "AI_PATH, /v1?a=b",
        "AI_PATH, /v1%2e",
        "AI_PATH, @other.example.invalid",
        "AI_AUTH, bearer",
        "AI_AUTH, NONE",
        "AI_MODEL, TEST model",
        "AI_TOOLS, ALL",
        "AI_TOOLS, agent",
        "AI_MAX_OUTPUT_PER_CALL, 0",
        "AI_MAX_OUTPUT_PER_CALL, 1000000",
        "AI_MAX_OUTPUT_PER_CALL, 4096.0",
    })
    void aWrongValueStopsTheStart(String name, String value) {
        if (name.startsWith("AI_")) {
            addAi();
        }
        environment.put("DOCVAULT_GATEWAY_" + name, value);

        StartRefusedException refused =
                assertThrows(StartRefusedException.class, () -> StartValues.read(environment));

        assertEquals("DOCVAULT_GATEWAY_" + name, refused.value());
        assertFalse(refused.toString().contains(value), refused::toString);
    }

    @Test
    void onlyTheOneAddressInTheSubnetIsTaken() throws Exception {
        Subnet four = Subnet.parse("192.0.2.128/25");
        assertEquals(
                InetAddress.ofLiteral("192.0.2.200"),
                four.ownAddress(addresses("127.0.0.1", "192.0.2.127", "192.0.2.200", "::1")));
        assertThrows(StartRefusedException.class, () -> four.ownAddress(addresses("192.0.2.127")));
        assertThrows(
                StartRefusedException.class,
                () -> four.ownAddress(addresses("192.0.2.129", "192.0.2.130")));

        Subnet six = Subnet.parse("2001:db8:0:1::/64");
        assertEquals(
                InetAddress.ofLiteral("2001:db8:0:1::5"),
                six.ownAddress(addresses("2001:db8:0:2::5", "2001:db8:0:1::5", "192.0.2.1")));
    }

    private String refused() {
        return assertThrows(StartRefusedException.class, () -> StartValues.read(environment))
                .value();
    }

    private static List<InetAddress> addresses(String... texts) {
        return Arrays.stream(texts).map(InetAddress::ofLiteral).toList();
    }
}
