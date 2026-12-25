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
class FaultsTest {

    private record Planted(String fault, String test, Executable run) {}

    @TestFactory
    Stream<DynamicTest> eachFaultIsFound() {
        return Stream.of(one(), two(), three(), four(), five())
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
                        "low_limit",
                        "theFlatAmountIsBetweenItsLimits",
                        () ->
                                new OtherJobCostsTest()
                                        .theFlatAmountIsBetweenItsLimits("2000", "2000")),
                new Planted(
                        "low_limit",
                        "theFlatAmountOfASideJobIsBetweenItsLimits",
                        () ->
                                new OtherJobCostsTest()
                                        .theFlatAmountOfASideJobIsBetweenItsLimits("800", "800")),
                new Planted(
                        "high_limit",
                        "theFlatAmountIsBetweenItsLimits",
                        () ->
                                new OtherJobCostsTest()
                                        .theFlatAmountIsBetweenItsLimits("200000", "4000")),
                new Planted(
                        "high_limit",
                        "theFlatAmountOfASideJobIsBetweenItsLimits",
                        () ->
                                new OtherJobCostsTest()
                                        .theFlatAmountOfASideJobIsBetweenItsLimits(
                                                "20000", "2400")),
                new Planted(
                        "above_salary_flat",
                        "aSalaryBelowTheLeastAmountIsAQuestion",
                        () -> new OtherJobCostsTest().aSalaryBelowTheLeastAmountIsAQuestion()),
                new Planted(
                        "above_salary_actual",
                        "costsAboveTheSalaryOrWithoutASalaryAreAQuestion",
                        () ->
                                new OtherJobCostsTest()
                                        .costsAboveTheSalaryOrWithoutASalaryAreAQuestion()),
                new Planted(
                        "no_salary",
                        "costsAboveTheSalaryOrWithoutASalaryAreAQuestion",
                        () ->
                                new OtherJobCostsTest()
                                        .costsAboveTheSalaryOrWithoutASalaryAreAQuestion()));
    }

    private static List<Planted> two() {
        return List.of(
                new Planted(
                        "no_salary",
                        "anEntryOfNobodyInTheReturnIsAQuestion",
                        () -> new OtherCostEntriesTest().anEntryOfNobodyInTheReturnIsAQuestion()),
                new Planted(
                        "whole_year",
                        "aPartOfAYearIsNeverReady",
                        () -> new PartTimeTest().aPartOfAYearIsNeverReady()),
                new Planted(
                        "state_silent",
                        "aPartOfAYearIsNeverReady",
                        () -> new PartTimeTest().aPartOfAYearIsNeverReady()),
                new Planted(
                        "federal_silent",
                        "aPartOfAYearIsNeverReady",
                        () -> new PartTimeTest().aPartOfAYearIsNeverReady()),
                new Planted(
                        "date_unchecked",
                        "aPartOfAYearIsNeverReady",
                        () -> new PartTimeTest().aPartOfAYearIsNeverReady()),
                new Planted(
                        "no_proof",
                        "theActualCostsTakeThePlaceOfTheFlatAmount",
                        () ->
                                new OtherJobCostsTest()
                                        .theActualCostsTakeThePlaceOfTheFlatAmount("2500")));
    }

    private static List<Planted> three() {
        return List.of(
                new Planted(
                        "not_replaced",
                        "theActualCostsTakeThePlaceOfTheFlatAmount",
                        () ->
                                new OtherJobCostsTest()
                                        .theActualCostsTakeThePlaceOfTheFlatAmount("2500")),
                new Planted(
                        "not_replaced",
                        "theActualCostsOfASideJobAreForItsOwnLine",
                        () -> new OtherJobCostsTest().theActualCostsOfASideJobAreForItsOwnLine()),
                new Planted(
                        "flat_and_actual",
                        "theFlatAmountAndTheActualCostsTogetherAreAQuestion",
                        () ->
                                new OtherJobCostsTest()
                                        .theFlatAmountAndTheActualCostsTogetherAreAQuestion(
                                                "line_213", false, "100000")),
                new Planted(
                        "flat_and_actual",
                        "theFlatAmountAndTheActualCostsTogetherAreAQuestion",
                        () ->
                                new OtherJobCostsTest()
                                        .theFlatAmountAndTheActualCostsTogetherAreAQuestion(
                                                "line_217", true, "10000")),
                new Planted(
                        "waits_for_replaced",
                        "twoMainJobsStayAQuestion",
                        () -> new OtherJobCostsTest().twoMainJobsStayAQuestion()),
                new Planted(
                        "never_waits",
                        "anOpenSalaryLeavesNoSum",
                        () -> new OtherCostEntriesTest().anOpenSalaryLeavesNoSum()),
                new Planted(
                        "weekly_stay",
                        "anOwnAmountForTheWeeklyStayIsInTheSum",
                        () ->
                                new OtherJobCostsTest()
                                        .anOwnAmountForTheWeeklyStayIsInTheSum(Who.ONE)));
    }

    private static List<Planted> four() {
        return List.of(
                new Planted(
                        "no_certificate",
                        "withoutACertificateTheYearIsNotWhole",
                        () -> new OtherCostEntriesTest().withoutACertificateTheYearIsNotWhole()),
                new Planted(
                        "weekly_stay",
                        "anOwnAmountForTheWeeklyStayIsInTheSum",
                        () ->
                                new OtherJobCostsTest()
                                        .anOwnAmountForTheWeeklyStayIsInTheSum(Who.TWO)),
                new Planted(
                        "side_job",
                        "theSumHasEachCostOfTheColumn",
                        () -> new OtherJobCostsTest().theSumHasEachCostOfTheColumn()),
                new Planted(
                        "unreadable",
                        "anUnreadableEntryGivesNoAmount",
                        () -> new OtherCostEntriesTest().anUnreadableEntryGivesNoAmount()),
                new Planted(
                        "zero",
                        "anEntryOfZeroIsAQuestion",
                        () -> new OtherCostEntriesTest().anEntryOfZeroIsAQuestion("0.00")),
                new Planted(
                        "below_zero",
                        "costsBelowZeroAreNotCounted",
                        () -> new OtherJobCostsTest().costsBelowZeroAreNotCounted()));
    }

    private static List<Planted> five() {
        return List.of(
                new Planted(
                        "yes_counts",
                        "eachOtherAnswerIsAQuestion",
                        () -> new PartTimeTest().eachOtherAnswerIsAQuestion("YES")),
                new Planted(
                        "unreadable_counts",
                        "eachOtherAnswerIsAQuestion",
                        () -> new PartTimeTest().eachOtherAnswerIsAQuestion("TEST-text")),
                new Planted(
                        "open_counts",
                        "withoutAnAnswerItIsAQuestion",
                        () -> new PartTimeTest().withoutAnAnswerItIsAQuestion()),
                new Planted(
                        "other_person",
                        "theAnswerOfTheOtherPersonDoesNotCount",
                        () -> new PartTimeTest().theAnswerOfTheOtherPersonDoesNotCount()),
                new Planted(
                        "no_is_open",
                        "withNoTheLineIsReady",
                        () -> new PartTimeTest().withNoTheLineIsReady(Who.ONE)),
                new Planted(
                        "asks_replaced",
                        "theActualCostsAndASideJobNeedNoAnswer",
                        () -> new PartTimeTest().theActualCostsAndASideJobNeedNoAnswer()),
                new Planted(
                        "asks_side",
                        "theActualCostsAndASideJobNeedNoAnswer",
                        () -> new PartTimeTest().theActualCostsAndASideJobNeedNoAnswer()),
                new Planted(
                        "state_silent",
                        "withoutAnAnswerItIsAQuestion",
                        () -> new PartTimeTest().withoutAnAnswerItIsAQuestion()),
                new Planted(
                        "federal_silent",
                        "withoutAnAnswerItIsAQuestion",
                        () -> new PartTimeTest().withoutAnAnswerItIsAQuestion()));
    }
}
