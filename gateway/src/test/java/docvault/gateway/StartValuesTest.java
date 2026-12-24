package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.gateway.StartValues.Source;
import java.net.InetAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
                // This gateway cannot call a provider yet, so it cannot be one of unit B.
                "DOCVAULT_GATEWAY_AI_ORIGIN",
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
    })
    void aWrongValueStopsTheStart(String name, String value) {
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
