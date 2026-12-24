package docvault.sandbox.fake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.sandbox.contract.SandboxContract;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** T-SBX-01 on the fake arm, and the proof that the contract test finds a broken arm. */
@Covers("NFR-20")
class FakeArmContractTest {

    /** Which check must find which broken promise. */
    private static final Map<BrokenPromise, String> FOUND_BY =
            Map.ofEntries(
                    Map.entry(
                            BrokenPromise.LEAVES_UNIT_BEHIND,
                            "a started unit is found until it is destroyed"),
                    Map.entry(
                            BrokenPromise.LEAVES_HIDDEN_NETWORK,
                            "a started unit is found until it is destroyed"),
                    Map.entry(BrokenPromise.SECOND_DESTROY_FAILS, "destroy can be repeated"),
                    Map.entry(BrokenPromise.DESTROYS_ALL_UNITS, "destroy ends only one attempt"),
                    Map.entry(
                            BrokenPromise.FORGETS_AT_RESTART,
                            "a new runner finds and destroys an old unit"),
                    Map.entry(
                            BrokenPromise.KEEPS_REST_OF_FAILED_START,
                            "a failed start leaves nothing"),
                    Map.entry(
                            BrokenPromise.KEEPS_SECRETS,
                            "the secrets are cleared after each start"),
                    Map.entry(
                            BrokenPromise.HIDES_CRASH,
                            "the exit code tells a good end from a crash"),
                    Map.entry(BrokenPromise.IGNORES_STOP, "a stop ends the waiting"),
                    Map.entry(BrokenPromise.IGNORES_DEADLINE, "the deadline ends the waiting"),
                    Map.entry(BrokenPromise.MISSES_LOSS, "a lost unit is noticed"),
                    Map.entry(BrokenPromise.REPORTS_GONE_UNIT, "a gone unit has no report"));

    @TestFactory
    Stream<DynamicTest> theFakeArmKeepsTheContract() {
        return SandboxContract.testsFor(new FakeArm(new FakeHost()));
    }

    @ParameterizedTest
    @EnumSource
    void theContractFindsABrokenArm(BrokenPromise promise) {
        Set<String> red = redChecks(new FakeArm(FakeHost.breaking(promise)));

        assertTrue(red.contains(FOUND_BY.get(promise)), promise + " made red: " + red);
    }

    /** A check that no broken arm makes red could be empty. */
    @Test
    void eachCheckFindsSomething() {
        List<String> checks =
                SandboxContract.testsFor(new FakeArm(new FakeHost()))
                        .map(DynamicTest::getDisplayName)
                        .toList();

        assertEquals(new TreeSet<>(checks), new TreeSet<>(FOUND_BY.values()));
    }

    private static Set<String> redChecks(FakeArm arm) {
        return SandboxContract.testsFor(arm)
                .filter(FakeArmContractTest::isRed)
                .map(DynamicTest::getDisplayName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static boolean isRed(DynamicTest check) {
        try {
            check.getExecutable().execute();
            return false;
        } catch (Throwable e) {
            return true;
        }
    }
}
