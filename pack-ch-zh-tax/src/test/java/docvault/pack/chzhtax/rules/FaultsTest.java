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
                        "refund",
                        "withoutTheRefundTheAppAsks",
                        () -> new HealthRulesTest().withoutTheRefundTheAppAsks()),
                new Planted(
                        "person",
                        "theCostsOfAnotherPersonNeedACheck",
                        () -> new HealthRulesTest().theCostsOfAnotherPersonNeedACheck()),
                new Planted(
                        "higher",
                        "aRefundAboveTheBillIsAQuestion",
                        () -> new HealthRulesTest().aRefundAboveTheBillIsAQuestion()),
                new Planted(
                        "twice",
                        "twoPapersOfOneIssuerAreAQuestion",
                        () -> new HealthRulesTest().twoPapersOfOneIssuerAreAQuestion()),
                new Planted(
                        "year",
                        "aBillOfAnotherYearIsAQuestion",
                        () ->
                                new HealthRulesTest()
                                        .aBillOfAnotherYearIsAQuestion(
                                                "2025-12-31", "health_other_year")));
    }

    private static List<Planted> two() {
        return List.of(
                new Planted(
                        "usable",
                        "anAmountInAnotherCurrencyIsNotCounted",
                        () -> new HealthRulesTest().anAmountInAnotherCurrencyIsNotCounted()),
                new Planted(
                        "not_covered",
                        "eachPaperGoesToItsLine",
                        () -> new HealthRulesTest().eachPaperGoesToItsLine()),
                new Planted(
                        "no_net",
                        "withoutANetIncomeThereIsNoDeduction",
                        () -> new HealthRulesTest().withoutANetIncomeThereIsNoDeduction()),
                new Planted(
                        "column",
                        "theOwnShareUsesLine310OfTheSameColumn",
                        () -> new HealthRulesTest().theOwnShareUsesLine310OfTheSameColumn()),
                new Planted(
                        "overview",
                        "anOverviewWithoutItsTotalIsAQuestion",
                        () -> new HealthRulesTest().anOverviewWithoutItsTotalIsAQuestion()));
    }

    private static List<Planted> three() {
        return List.of(
                new Planted(
                        "precise",
                        "withoutTheRefundTheAppAsks",
                        () -> new HealthRulesTest().withoutTheRefundTheAppAsks()),
                new Planted(
                        "floor",
                        "onlyTheCostsAboveTheOwnShareCount",
                        () -> new HealthRulesTest().onlyTheCostsAboveTheOwnShareCount("499", "0")),
                new Planted(
                        "below",
                        "aNetIncomeBelowZeroStaysAQuestion",
                        () -> new TaxableIncomeTest().aNetIncomeBelowZeroStaysAQuestion()),
                new Planted(
                        "min",
                        "aDonationCountsFromTheMinimumToTheLimit",
                        () ->
                                new TaxableIncomeTest()
                                        .aDonationCountsFromTheMinimumToTheLimit("99.99", "0")),
                new Planted(
                        "reach",
                        "aDonationCountsFromTheMinimumToTheLimit",
                        () ->
                                new TaxableIncomeTest()
                                        .aDonationCountsFromTheMinimumToTheLimit("100.00", "100")));
    }

    private static List<Planted> four() {
        return List.of(
                new Planted(
                        "limit",
                        "aDonationCountsFromTheMinimumToTheLimit",
                        () ->
                                new TaxableIncomeTest()
                                        .aDonationCountsFromTheMinimumToTheLimit("2001", "2000")),
                new Planted(
                        "gift_twice",
                        "aDonationThatIsNotClearIsAQuestion",
                        () -> new TaxableIncomeTest().aDonationThatIsNotClearIsAQuestion()),
                new Planted(
                        "gift_year",
                        "aDonationThatIsNotClearIsAQuestion",
                        () -> new TaxableIncomeTest().aDonationThatIsNotClearIsAQuestion()),
                new Planted(
                        "gift_child",
                        "theDonationOfAChildIsNotOfTheReturn",
                        () -> new TaxableIncomeTest().theDonationOfAChildIsNotOfTheReturn()),
                new Planted(
                        "parts",
                        "anOpenLineLeavesTheTotalOpen",
                        () -> new TaxableIncomeTest().anOpenLineLeavesTheTotalOpen()));
    }

    private static List<Planted> five() {
        return List.of(
                new Planted(
                        "floor",
                        "theTaxableIncomeIsNeverBelowZero",
                        () -> new TaxableIncomeTest().theTaxableIncomeIsNeverBelowZero()),
                new Planted(
                        "francs",
                        "anAmountInAnotherCurrencyIsNotTakenOff",
                        () -> new TaxableIncomeTest().anAmountInAnotherCurrencyIsNotTakenOff()),
                new Planted(
                        "below_note",
                        "aNetIncomeBelowZeroStaysAQuestion",
                        () -> new TaxableIncomeTest().aNetIncomeBelowZeroStaysAQuestion()));
    }
}
