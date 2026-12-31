package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.RoleRights;
import docvault.service.db.RowSecurity;
import docvault.service.db.SchemaAge;
import docvault.service.storage.ObjectStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-OPS-01: a good case and faults for the rule of each start check. */
@Covers({"NFR-12", "NFR-17", "NFR-62"})
class StartRulesTest {

    private static final RoleRights APP = role("docvault_app", 0);
    private static final RoleRights WORKER = role("docvault_worker", 0);

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://localhost",
                "https://app.localhost:8443",
                "https://a-b.test-1.example:1",
                "https://app.example:65535"
            })
    void anOriginHasOnlyAHostAndAPort(String origin) {
        assertTrue(StartRules.isOrigin(origin));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "http://app.example",
                "HTTPS://app.example",
                "https://App.example",
                "https://",
                "https://app.example/",
                "https://app.example/path",
                "https://app.example?a=b",
                "https://app.example#a",
                "https://user@app.example",
                "https://app.example:",
                "https://app.example:0",
                "https://app.example:443",
                "https://app.example:65536",
                "https://app.example:99999",
                "https://.example",
                "https://app..example",
                "https://-app.example",
                "https://app.example ",
                "https://app.example\n",
                "https://app.example,https://other.example",
                "https://*.example",
                "app.example",
                "null"
            })
    void anotherOriginIsRefused(String origin) {
        assertFalse(StartRules.isOrigin(origin));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://id.example/realms/docvault",
                "https://localhost:8444/realms/docvault",
                "https://[::1]:8444/realms/TEST-realm",
                "https://app.example/test-id/realms/docvault",
                "https://127.0.0.1:65535/realms/docvault",
                "https://id.example/realms/..docvault"
            })
    void theAddressOfTheLoginNamesARealm(String address) {
        assertTrue(StartRules.isRealm(address));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "http://id.example/realms/docvault",
                "id.example/realms/docvault",
                "https://id.example",
                "https://id.example/realms/",
                "https://id.example/realms/docvault/",
                "https://id.example/realms/docvault/account",
                "https://id.example/realms/docvault?a=b",
                "https://id.example/realms/docvault#a",
                "https://user@id.example/realms/docvault",
                "https://id.example//realms/docvault",
                "https://id.example:a:b/realms/docvault",
                "https://id.example:0/realms/docvault",
                "https://id.example:65536/realms/docvault",
                "https://id.example:99999999999/realms/docvault",
                "https://-/realms/docvault",
                "https://[::1/realms/docvault",
                "https://id.example/realms/.",
                "https://id.example/realms/..",
                "https://id.example/../realms/docvault",
                "https://id.example/realms/docvault\n"
            })
    void anotherAddressOfTheLoginIsRefused(String address) {
        assertFalse(StartRules.isRealm(address));
    }

    @Test
    void aLoginNeedsTheForcedCookie() {
        assertTrue(StartRules.isCookieSecure(false, List.of()));
        assertTrue(StartRules.isCookieSecure(true, List.of("true")));

        assertFalse(StartRules.isCookieSecure(true, List.of()));
        assertFalse(StartRules.isCookieSecure(true, List.of("false")));
        assertFalse(StartRules.isCookieSecure(true, List.of("true", "false")));
    }

    @Test
    void aBuildStartsOnItsSchemaAndOnANewerOneThatAcceptsIt() {
        assertTrue(StartRules.doesSchemaFit(10, new SchemaAge("10", 10)));
        assertTrue(StartRules.doesSchemaFit(10, new SchemaAge("10", 3)));
        assertTrue(StartRules.doesSchemaFit(10, new SchemaAge("11", 10)));
        assertTrue(StartRules.doesSchemaFit(9, new SchemaAge("10", 3)));

        assertFalse(StartRules.doesSchemaFit(10, new SchemaAge("9", 3)));
        assertFalse(StartRules.doesSchemaFit(10, new SchemaAge("11", 11)));
        assertFalse(StartRules.doesSchemaFit(9, new SchemaAge("10", 10)));
    }

    @Test
    void anUnknownAgeOfTheSchemaIsRefused() {
        assertFalse(StartRules.doesSchemaFit(10, new SchemaAge("11", 0)));
        assertFalse(StartRules.doesSchemaFit(10, new SchemaAge("11", -1)));
        for (String version : List.of("", "10.1", "010", " 10", "TEST", "9999999999")) {
            assertFalse(StartRules.doesSchemaFit(10, new SchemaAge(version, 3)), version);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "10.0.0.0/8", "::1", "[::1]", "fd00::/64", "web"})
    void anAddressARangeAndANameAreGoodProxies(String proxy) {
        assertTrue(StartRules.areProxiesValid(List.of(proxy)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "0.0.0.0/0",
                "::/0",
                "10.0.0.0/0",
                "10.0.0.0/00",
                "10.0.0.0/+0",
                "10.0.0.0/-0",
                "10.0.0.0/",
                "10.0.0.0/0.0.0.0",
                "",
                " ",
                "*"
            })
    void aRangeWithEachAddressIsRefused(String proxy) {
        assertFalse(StartRules.areProxiesValid(List.of(proxy)));
        assertFalse(StartRules.areProxiesValid(List.of("127.0.0.1", proxy)));
    }

    @Test
    void anEmptyListOfProxiesIsRefused() {
        assertFalse(StartRules.areProxiesValid(List.of()));
    }

    /** The list of docs/spec/09, section 7.3. */
    @Test
    void ourOwnOptionsArePermitted() {
        assertTrue(
                StartRules.areOptionsPermitted(
                        List.of(
                                "-XX:MaxRAMPercentage=65",
                                "-XX:+ExitOnOutOfMemoryError",
                                "-XX:-HeapDumpOnOutOfMemoryError",
                                "-XX:+DisableAttachMechanism",
                                "-XX:-CreateCoredumpOnCrash",
                                "-XX:-UsePerfData",
                                "-XX:ErrorFile=/tmp/java_error.log",
                                "-Djava.io.tmpdir=/tmp",
                                "")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "-agentlib:jdwp=transport=dt_socket,server=y",
                "-agentpath:/TEST/agent.so",
                "-javaagent:/TEST/agent.jar",
                "-Xrunjdwp:transport=dt_socket",
                "-XX:StartFlightRecording",
                "-XX:StartFlightRecording=duration=1s",
                "-XX:StartFlightRecording:filename=TEST",
                "-XX:+FlightRecorder",
                "-XX:+HeapDumpOnOutOfMemoryError",
                "-XX:+HeapDumpBeforeFullGC",
                "-Dcom.sun.management.jmxremote",
                "-Dcom.sun.management.jmxremote.port=1"
            })
    void anOptionThatOpensTheProcessIsRefused(String option) {
        assertFalse(StartRules.areOptionsPermitted(List.of("-Xmx1g", option)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "-javaagent:/TEST/agent.jar",
                "-Xmx1g  -javaagent:/TEST/agent.jar",
                "-Xmx1g\t'-javaagent:/TEST/agent.jar'",
                "-\"javaagent:/TEST/agent.jar\""
            })
    void anOptionInAVariableIsFound(String text) {
        for (String name : List.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS")) {
            assertFalse(
                    StartRules.areOptionsPermitted(JavaOptions.inVariables(Map.of(name, text))));
        }
        assertTrue(StartRules.areOptionsPermitted(JavaOptions.inVariables(Map.of("TEST", text))));
    }

    @Test
    void aLevelBelowInfoIsRefused() {
        assertTrue(
                StartRules.areLogLevelsPermitted(
                        List.of("OFF", "ERROR", "warn", "WARNING", "Info", "inherit")));

        for (String level : List.of("DEBUG", "debug", "TRACE", "FINE", "CONFIG", "ALL", "500")) {
            assertFalse(StartRules.areLogLevelsPermitted(List.of("INFO", level)), level);
        }
    }

    @Test
    void eachStrongRightOfEachRoleIsRefused() {
        assertTrue(StartRules.areRolesWeak(List.of(APP, WORKER)));

        for (int right = 1; right <= 4; right++) {
            assertFalse(StartRules.areRolesWeak(List.of(role("docvault_app", right), WORKER)));
            assertFalse(StartRules.areRolesWeak(List.of(APP, role("docvault_worker", right))));
        }
    }

    @Test
    void aRoleThatIsNotInTheAnswerIsRefused() {
        assertFalse(StartRules.areRolesWeak(List.of()));
        assertFalse(StartRules.areRolesWeak(List.of(APP)));
        assertFalse(StartRules.areRolesWeak(List.of(APP, role("docvault_other", 0))));
    }

    @Test
    void eachTableNeedsBothSwitches() {
        RowSecurity good = new RowSecurity(true, true);
        List<Boolean> answers = new ArrayList<>();
        for (RowSecurity table :
                List.of(
                        good,
                        new RowSecurity(true, false),
                        new RowSecurity(false, true),
                        new RowSecurity(false, false))) {
            answers.add(StartRules.isRowSecurityOn(List.of(good, table)));
        }

        assertEquals(List.of(true, false, false, false), answers);
        assertFalse(StartRules.isRowSecurityOn(List.of()));
    }

    /** The number of the right that the role has. With 0 it has none. */
    private static RoleRights role(String name, int right) {
        return new RoleRights(name, right == 1, right == 2, right == 3, right == 4);
    }

    /** The default of L18 is exactly at the limit. */
    @Test
    void anUnfinishedUploadStaysTwoTimesAsLongAsTheLongestWrite() {
        Duration limit = ObjectStore.LONGEST_WRITE.multipliedBy(2);

        assertEquals(Duration.ofHours(1), limit);
        assertTrue(StartRules.isLongerThanEachWrite(limit, ObjectStore.LONGEST_WRITE));
        assertFalse(
                StartRules.isLongerThanEachWrite(limit.minusMillis(1), ObjectStore.LONGEST_WRITE));
    }
}
