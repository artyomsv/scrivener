package docvault.pack.chzhtax.rules;

import docvault.arch.Covers;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.function.Executable;

/**
 * A test run, not for merge: each test here must be red. The same tests are green without a fault.
 */
@Covers("FR-80")
@SuppressWarnings("JUnitMethodInvoked") // each test runs once more with one fault
class ChildFaultsTest {

    private record Planted(String fault, String test, Executable run) {}

    @TestFactory
    Stream<DynamicTest> eachFaultIsFound() {
        return Stream.of(one(), two(), three())
                .flatMap(List::stream)
                .map(planted ->
                        DynamicTest.dynamicTest(
                                planted.fault() + " in " + planted.test(), () -> run(planted)));
    }

    private static void run(Planted planted) throws Throwable {
        Fault.ACTIVE.add(planted.fault());
        try {
            planted.run().execute();
        } finally {
            Fault.ACTIVE.clear();
        }
    }

    private static List<Planted> one() {
        return List.of(
                new Planted(
                        "open_child",
                        "eachChildNeedsItsOwnAnswer",
                        () -> new ChildUpkeepTest().eachChildNeedsItsOwnAnswer()),
                new Planted(
                        "minor_not_asked",
                        "eachChildNeedsItsOwnAnswer",
                        () -> new ChildUpkeepTest().eachChildNeedsItsOwnAnswer()),
                new Planted(
                        "adult_not_asked",
                        "anAdultChildNeedsBoth",
                        () -> new ChildUpkeepTest().anAdultChildNeedsBoth()),
                new Planted(
                        "asks_all_adults",
                        "anAdultChildWithoutEducationNeedsNoAnswer",
                        () -> new ChildUpkeepTest().anAdultChildWithoutEducationNeedsNoAnswer()),
                new Planted(
                        "ignores_education",
                        "aClearNumberOfAdultChildrenCounts",
                        () ->
                                new ChildUpkeepTest()
                                        .aClearNumberOfAdultChildrenCounts(
                                                "1", "YES", "YES", "9400", "6800")));
    }

    private static List<Planted> two() {
        return List.of(
                new Planted(
                        "ignores_upkeep",
                        "aClearNumberOfAdultChildrenCounts",
                        () ->
                                new ChildUpkeepTest()
                                        .aClearNumberOfAdultChildrenCounts(
                                                "2", "YES", "NO", "9400", "6800")),
                new Planted(
                        "which_adult",
                        "anUnclearAdultChildIsAQuestion",
                        () -> new ChildUpkeepTest().anUnclearAdultChildIsAQuestion()),
                new Planted(
                        "no_is_yes",
                        "yesGivesTheDeductionAndNoGivesNone",
                        () -> new ChildUpkeepTest().yesGivesTheDeductionAndNoGivesNone()),
                new Planted(
                        "never_answered",
                        "yesGivesTheDeductionAndNoGivesNone",
                        () -> new ChildUpkeepTest().yesGivesTheDeductionAndNoGivesNone()),
                new Planted(
                        "next_year",
                        "aChildOfTheNextYearNeedsNoAnswer",
                        () -> new ChildUpkeepTest().aChildOfTheNextYearNeedsNoAnswer()));
    }

    private static List<Planted> three() {
        return List.of(
                new Planted(
                        "no_note",
                        "anAdultChildNeedsBoth",
                        () -> new ChildUpkeepTest().anAdultChildNeedsBoth()),
                new Planted(
                        "two_answers",
                        "aTextThatNobodyCanReadIsNoAnswer",
                        () -> new ChildUpkeepTest().aTextThatNobodyCanReadIsNoAnswer()),
                new Planted(
                        "premium",
                        "aChildOrASupportedPersonCountsWithTheDeduction",
                        () ->
                                new PremiumDoubtsTest()
                                        .aChildOrASupportedPersonCountsWithTheDeduction()));
    }
}
