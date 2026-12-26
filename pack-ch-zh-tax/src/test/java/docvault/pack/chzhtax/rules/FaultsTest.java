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
        return Stream.of(one(), two())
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
                        "sum_francs",
                        "anAmountInAnotherCurrencyIsNotAdded",
                        () -> new TotalRulesTest().anAmountInAnotherCurrencyIsNotAdded()),
                new Planted(
                        "sum_parts",
                        "aLineWithoutAnAmountLeavesTheTotalOpen",
                        () -> new TotalRulesTest().aLineWithoutAnAmountLeavesTheTotalOpen()),
                new Planted(
                        "sum_note",
                        "theIncomeIsTheSumOfItsRoundedLines",
                        () -> new TotalRulesTest().theIncomeIsTheSumOfItsRoundedLines()),
                new Planted(
                        "exact",
                        "theIncomeIsTheSumOfItsRoundedLines",
                        () -> new TotalRulesTest().theIncomeIsTheSumOfItsRoundedLines()),
                new Planted(
                        "side_open",
                        "aLineWithoutAnAmountLeavesTheTotalOpen",
                        () -> new TotalRulesTest().aLineWithoutAnAmountLeavesTheTotalOpen()));
    }

    private static List<Planted> two() {
        return List.of(
                new Planted(
                        "forgotten",
                        "oneSideAloneNeedsTheWordOfTheUser",
                        () -> new TotalRulesTest().oneSideAloneNeedsTheWordOfTheUser()),
                new Planted(
                        "added",
                        "eachColumnHasItsOwnDeductions",
                        () -> new TotalRulesTest().eachColumnHasItsOwnDeductions()),
                new Planted(
                        "added",
                        "withoutTheAnswerTheNetIncomeIsNotReady",
                        () ->
                                new TotalRulesTest()
                                        .withoutTheAnswerTheNetIncomeIsNotReady("complete_income")),
                new Planted(
                        "below_zero",
                        "aNetIncomeBelowZeroIsAQuestion",
                        () -> new TotalRulesTest().aNetIncomeBelowZeroIsAQuestion()),
                new Planted(
                        "net_note",
                        "theIncomeIsTheSumOfItsRoundedLines",
                        () -> new TotalRulesTest().theIncomeIsTheSumOfItsRoundedLines()));
    }
}
