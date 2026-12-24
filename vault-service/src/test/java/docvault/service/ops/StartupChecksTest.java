package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.log.LogLines;
import docvault.service.ops.StartupChecks.Check;
import io.quarkus.runtime.LaunchMode;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The frame of the start checks, and how it finds the values in the configuration. */
class StartupChecksTest {

    @Test
    void theFirstFaultStopsTheStartWithOnlyItsCode() {
        List<Check> checks =
                List.of(
                        new Check(StartFault.ORIGIN_NOT_VALID, () -> true),
                        new Check(StartFault.PROXY_NOT_VALID, () -> false),
                        new Check(
                                StartFault.RLS_MISSING,
                                () -> {
                                    throw new AssertionError("This check must not run");
                                }));

        List<JsonObject> lines =
                LogLines.of(() -> {
                    IllegalStateException fault =
                            assertThrows(
                                    IllegalStateException.class, () -> StartupChecks.run(checks));
                    assertEquals("proxy_not_valid", fault.getMessage());
                    assertNull(fault.getCause());
                });

        assertEquals(1, lines.size(), lines::toString);
        assertEquals("start_refused", lines.getFirst().getString("event"));
        assertEquals("proxy_not_valid", lines.getFirst().getString("failureCode"));
    }

    @Test
    void withoutAFaultThereIsNoLine() {
        List<Check> checks = List.of(new Check(StartFault.ORIGIN_NOT_VALID, () -> true));

        assertEquals(
                List.of(), LogLines.of(() -> assertDoesNotThrow(() -> StartupChecks.run(checks))));
    }

    @Test
    void aFaultOfTheHostIsAWarningOnlyInATestOfQuarkus() {
        List<Check> checks = StartupChecks.checksOfTheHost(new HostState("", "", "", "", ""));

        List<JsonObject> warnings =
                LogLines.of(() ->
                        assertDoesNotThrow(() -> StartupChecks.runOnHost(checks, LaunchMode.TEST)));
        assertEquals(
                List.of("disk_writable", "swap_active", "core_dump_active"),
                warnings.stream().map(line -> line.getString("failureCode")).toList());
        for (JsonObject line : warnings) {
            assertEquals("start_warned", line.getString("event"));
            assertEquals("WARN", line.getString("level"));
        }

        for (LaunchMode mode : List.of(LaunchMode.NORMAL, LaunchMode.DEVELOPMENT)) {
            List<JsonObject> lines =
                    LogLines.of(() ->
                            assertThrows(
                                    IllegalStateException.class,
                                    () -> StartupChecks.runOnHost(checks, mode)));
            assertEquals(1, lines.size(), lines::toString);
            assertEquals("start_refused", lines.getFirst().getString("event"));
            assertEquals("disk_writable", lines.getFirst().getString("failureCode"));
        }
    }

    @Test
    void eachSpellingOfALogLevelIsFound() {
        assertEquals(List.of("WARN"), inFile(Map.of("quarkus.log.level", "WARN")).logLevels());
        for (String name :
                List.of(
                        "quarkus.log.category.\"test.Library\".level",
                        "quarkus.log.category.test.level")) {
            assertEquals(List.of("TRACE"), inFile(Map.of(name, "TRACE")).logLevels(), name);
        }
        assertTrue(
                inEnvironment(Map.of("QUARKUS_LOG_CATEGORY__TEST_LIBRARY__LEVEL", "TRACE"))
                        .logLevels()
                        .contains("TRACE"));
        assertEquals(List.of(), inFile(Map.of("quarkus.log.console.level", "TRACE")).logLevels());
    }

    @Test
    void aLoginIsFoundByAnyOfItsKeys() {
        StartConfig other = inFile(Map.of("quarkus.http.port", "0"));
        StartConfig login = inFile(Map.of("quarkus.oidc.client-id", "TEST-client"));
        StartConfig forced =
                inFile(Map.of("quarkus.oidc.authentication.cookie-force-secure", "true"));
        StartConfig second =
                inEnvironment(
                        Map.of("QUARKUS_OIDC__TEST__AUTHENTICATION_COOKIE_FORCE_SECURE", "false"));

        assertFalse(other.hasLogin());
        assertTrue(login.hasLogin());
        assertEquals(List.of(), login.secureCookies());
        assertTrue(forced.hasLogin());
        assertEquals(List.of("true"), forced.secureCookies());
        assertTrue(second.secureCookies().contains("false"));
    }

    @Test
    void aMissingOrEmptyValueIsEmpty() {
        for (Map<String, String> values :
                List.of(
                        Map.<String, String>of(),
                        Map.of(
                                "docvault.public-origin",
                                "",
                                "quarkus.http.proxy.trusted-proxies",
                                ""))) {
            assertEquals("", inFile(values).origin());
            assertEquals(List.of(), inFile(values).trustedProxies());
        }
        assertEquals(
                List.of("127.0.0.1", "10.0.0.0/8"),
                inFile(Map.of("quarkus.http.proxy.trusted-proxies", "127.0.0.1,10.0.0.0/8"))
                        .trustedProxies());
    }

    private static StartConfig inFile(Map<String, String> values) {
        return new StartConfig(
                new SmallRyeConfigBuilder()
                        .withSources(new PropertiesConfigSource(values, "TEST-file", 100))
                        .build());
    }

    private static StartConfig inEnvironment(Map<String, String> values) {
        return new StartConfig(
                new SmallRyeConfigBuilder().withSources(new EnvConfigSource(values, 300)).build());
    }
}
