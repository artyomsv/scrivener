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
        return Stream.of(one(), two(), three(), four())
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
                        "cost_limit",
                        "theFlatAmountHasALimit",
                        () -> new DeductionRulesTest().theFlatAmountHasALimit("9000000", "6000")),
                new Planted(
                        "cost_limit",
                        "twoBanksHaveOneLimit",
                        () -> new DeductionRulesTest().twoBanksHaveOneLimit()),
                new Planted(
                        "both",
                        "theUserChoosesAndTheStepsShowBoth",
                        () -> new DeductionRulesTest().theUserChoosesAndTheStepsShowBoth()),
                new Planted(
                        "always_flat",
                        "theUserChoosesAndTheStepsShowBoth",
                        () -> new DeductionRulesTest().theUserChoosesAndTheStepsShowBoth()),
                new Planted(
                        "total_as_base",
                        "theTotalOfTheStatementIsNotTheBase",
                        () -> new DeductionRulesTest().theTotalOfTheStatementIsNotTheBase()));
    }

    private static List<Planted> two() {
        return List.of(
                new Planted(
                        "value_missing",
                        "aStatementWithoutItsValueIsNotLeftOut",
                        () -> new DeductionRulesTest().aStatementWithoutItsValueIsNotLeftOut()),
                new Planted(
                        "usable",
                        "anAmountThatNobodyCanUseGivesNone",
                        () ->
                                new DeductionRulesTest()
                                        .anAmountThatNobodyCanUseGivesNone(
                                                "FLAT",
                                                "securities_value=-0.01",
                                                "pension_amount_unusable")),
                new Planted(
                        "usable",
                        "anAmountThatNobodyCanUseGivesNone",
                        () ->
                                new DeductionRulesTest()
                                        .anAmountThatNobodyCanUseGivesNone(
                                                "ACTUAL",
                                                "expense_item=0.01 USD",
                                                "pension_amount_unusable")),
                new Planted(
                        "two_values",
                        "twoValuesOnOneStatementGiveNoAmount",
                        () -> new DeductionRulesTest().twoValuesOnOneStatementGiveNoAmount()),
                new Planted(
                        "two_papers",
                        "twoStatementsOfOneBankAreAQuestion",
                        () -> new DeductionRulesTest().twoStatementsOfOneBankAreAQuestion()));
    }

    private static List<Planted> three() {
        return List.of(
                new Planted(
                        "zero",
                        "aChoiceThatLosesTheDeductionIsAQuestion",
                        () -> new DeductionRulesTest().aChoiceThatLosesTheDeductionIsAQuestion()),
                new Planted(
                        "owner",
                        "aStatementOfAnOlderChildIsAQuestion",
                        () -> new DeductionRulesTest().aStatementOfAnOlderChildIsAQuestion()),
                new Planted(
                        "always_couple",
                        "aSinglePersonHasItsLimits",
                        () ->
                                new DeductionRulesTest()
                                        .aSinglePersonHasItsLimits("10501", "10500", "10501")),
                new Planted(
                        "always_single",
                        "aCoupleHasItsLimits",
                        () ->
                                new DeductionRulesTest()
                                        .aCoupleHasItsLimits("21000", "21000", "10600")),
                new Planted(
                        "party_open",
                        "aReceiptThatSaysNotEnoughGivesNoAmount",
                        () -> new DeductionRulesTest().aReceiptThatSaysNotEnoughGivesNoAmount()));
    }

    private static List<Planted> four() {
        return List.of(
                new Planted(
                        "no_amount",
                        "aReceiptThatSaysNotEnoughGivesNoAmount",
                        () -> new DeductionRulesTest().aReceiptThatSaysNotEnoughGivesNoAmount()),
                new Planted(
                        "party_owner",
                        "aDonationThatDoesNotCountGivesNoAmount",
                        () -> new DeductionRulesTest().aDonationThatDoesNotCountGivesNoAmount()),
                new Planted(
                        "party_usable",
                        "aDonationThatDoesNotCountGivesNoAmount",
                        () -> new DeductionRulesTest().aDonationThatDoesNotCountGivesNoAmount()),
                new Planted(
                        "party_two_papers",
                        "twoReceiptsOfOneDayAreAQuestion",
                        () -> new DeductionRulesTest().twoReceiptsOfOneDayAreAQuestion()),
                new Planted(
                        "party_two_amounts",
                        "twoAmountsOnOneReceiptAreAQuestion",
                        () -> new DeductionRulesTest().twoAmountsOnOneReceiptAreAQuestion()));
    }
}
