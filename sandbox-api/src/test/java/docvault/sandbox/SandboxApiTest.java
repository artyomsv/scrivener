package docvault.sandbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.job.contract.FailureCode;
import docvault.job.contract.ToolSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

class SandboxApiTest {

    private static final Resources SMALL = new Resources(1, 1, 1, 1, 1);
    private static final AiRoute ROUTE =
            new AiRoute(
                    "TEST-provider",
                    "https://ai.invalid",
                    "/",
                    "TEST",
                    "TEST-model",
                    ToolSet.NONE,
                    1,
                    1,
                    1,
                    1);

    /** No logs, exec, copy or pause (part 04, section 14). */
    @Test
    void anArmHasOnlyThePermittedMethods() {
        Set<String> names =
                Stream.of(SandboxRuntime.class.getMethods())
                        .map(Method::getName)
                        .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(
                Set.of("checkHost", "start", "await", "gatewayReport", "destroy", "discover"),
                names);
    }

    @ParameterizedTest
    @EnumSource
    void onlyAWallStopsTheJobForGood(UnitStartException.Code code) {
        boolean wall = code.name().startsWith("WALL_");

        assertEquals(
                wall ? FailureCode.ISOLATION_NOT_PROVEN : FailureCode.SANDBOX_START_FAILED,
                code.failureCode());
    }

    @Test
    void onlyUnitBHasAnAiRoute() {
        assertEquals(Optional.of(ROUTE), spec(SandboxKind.B, Optional.of(ROUTE)).ai());
        assertThrows(IllegalArgumentException.class, () -> spec(SandboxKind.A, Optional.of(ROUTE)));
        assertThrows(IllegalArgumentException.class, () -> spec(SandboxKind.B, Optional.empty()));
    }

    @Test
    void onlyAnExitHasAnExitCode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new UnitEnd(EndKind.LOST, OptionalInt.of(0), 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new UnitEnd(EndKind.EXITED, OptionalInt.empty(), 0));
    }

    private static UnitSpec spec(SandboxKind kind, Optional<AiRoute> ai) {
        return new UnitSpec(
                new UnitRef(new UUID(0, 1), 1),
                kind,
                "TEST-sandbox",
                "TEST-gateway",
                SMALL,
                SMALL,
                ai,
                List.of(),
                Duration.ofMinutes(1),
                "TEST-certificate");
    }
}
