package docvault.sandbox.contract;

import org.junit.jupiter.api.DynamicTest;

import java.util.stream.Stream;

/** T-SBX-01. A test class of an arm gives these tests back from a method with "TestFactory". */
public final class SandboxContract {

    /** One check of the contract. */
    private interface Check {
        void run(ContractCase contractCase) throws Exception;
    }

    private SandboxContract() {}

    public static Stream<DynamicTest> testsFor(ArmUnderTest arm) {
        return Stream.of(
                test(
                        arm,
                        "a started unit is found until it is destroyed",
                        ContractCase::aUnitIsFoundUntilItIsDestroyed),
                test(
                        arm,
                        "the exit code tells a good end from a crash",
                        ContractCase::theExitCodeIsReported),
                test(arm, "a stop ends the waiting", ContractCase::aStopEndsTheWaiting),
                test(arm, "the deadline ends the waiting", ContractCase::theDeadlineEndsTheWaiting),
                test(arm, "destroy can be repeated", ContractCase::destroyCanBeRepeated),
                test(arm, "destroy ends only one attempt", ContractCase::destroyEndsOnlyOneAttempt),
                test(
                        arm,
                        "a new runner finds and destroys an old unit",
                        ContractCase::aNewRunnerFindsAnOldUnit),
                test(arm, "a failed start leaves nothing", ContractCase::aFailedStartLeavesNothing),
                test(
                        arm,
                        "the secrets are cleared after each start",
                        ContractCase::theSecretsAreCleared),
                test(arm, "a lost unit is noticed", ContractCase::aLostUnitIsNoticed),
                test(arm, "a gone unit has no report", ContractCase::aGoneUnitHasNoReport));
    }

    private static DynamicTest test(ArmUnderTest arm, String name, Check check) {
        return DynamicTest.dynamicTest(
                name,
                () -> {
                    ContractCase contractCase = new ContractCase(arm);
                    try {
                        check.run(contractCase);
                    } finally {
                        contractCase.cleanUp();
                    }
                });
    }
}
