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
                        "min",
                        "theLowerIncomeDecides",
                        () -> new TwoEarnersTest().theLowerIncomeDecides("8601", "6200", "8600")),
                new Planted(
                        "below_min",
                        "theLowerIncomeDecides",
                        () -> new TwoEarnersTest().theLowerIncomeDecides("1", "1", "1")),
                new Planted(
                        "max",
                        "theLowerIncomeDecides",
                        () -> new TwoEarnersTest().theLowerIncomeDecides("28202", "6200", "14100")),
                new Planted(
                        "higher",
                        "theLowerIncomeCanBeThatOfPerson1",
                        () -> new TwoEarnersTest().theLowerIncomeCanBeThatOfPerson1()),
                new Planted(
                        "single",
                        "aSinglePersonHasAnEmptyLine",
                        () -> new TwoEarnersTest().aSinglePersonHasAnEmptyLine()));
    }

    private static List<Planted> two() {
        return List.of(
                new Planted(
                        "purchase",
                        "aPurchaseIntoPillar3aIsAQuestionIfItChangesTheLine",
                        () ->
                                new TwoEarnersTest()
                                        .aPurchaseIntoPillar3aIsAQuestionIfItChangesTheLine()),
                new Planted(
                        "shared",
                        "aPurchaseWithoutAPersonIsAQuestionIfItChangesTheLine",
                        () ->
                                new TwoEarnersTest()
                                        .aPurchaseWithoutAPersonIsAQuestionIfItChangesTheLine()),
                new Planted(
                        "allowance",
                        "aDailyAllowanceCountsForTheFederalTax",
                        () -> new TwoEarnersTest().aDailyAllowanceCountsForTheFederalTax()),
                new Planted(
                        "family",
                        "aFamilyAllowanceIsAQuestion",
                        () -> new TwoEarnersTest().aFamilyAllowanceIsAQuestion()),
                new Planted(
                        "together",
                        "workOfItsOwnCanBeWorkTogether",
                        () -> new TwoEarnersTest().workOfItsOwnCanBeWorkTogether()));
    }

    private static List<Planted> three() {
        return List.of(
                new Planted(
                        "fund",
                        "pensionPaymentsOfThePersonComeOff",
                        () -> new TwoEarnersTest().pensionPaymentsOfThePersonComeOff()),
                new Planted(
                        "owner",
                        "aPaymentOfTheOtherPersonChangesNothing",
                        () -> new TwoEarnersTest().aPaymentOfTheOtherPersonChangesNothing()),
                new Planted(
                        "usable",
                        "anAmountThatIsNoneIsNotCounted",
                        () -> new TwoEarnersTest().anAmountThatIsNoneIsNotCounted("-1", "CHF")),
                new Planted(
                        "parts",
                        "anOpenIncomeLeavesTheLineOpen",
                        () -> new TwoEarnersTest().anOpenIncomeLeavesTheLineOpen()),
                new Planted(
                        "source",
                        "onlyTheFederalLineNamesTheCircular",
                        () -> new TwoEarnersTest().onlyTheFederalLineNamesTheCircular()));
    }

    private static List<Planted> four() {
        return List.of(
                new Planted(
                        "beside",
                        "theOwnEntryBesideWorkOfItsOwnIsAQuestion",
                        () -> new TwoEarnersTest().theOwnEntryBesideWorkOfItsOwnIsAQuestion()),
                new Planted(
                        "limit",
                        "aboveTheLimitAPersonMustLook",
                        () -> new DebtInterestTest().aboveTheLimitAPersonMustLook()),
                new Planted(
                        "estate",
                        "anOwnAmountOfRealEstateRaisesTheLimit",
                        () -> new DebtInterestTest().anOwnAmountOfRealEstateRaisesTheLimit()),
                new Planted(
                        "interest_parts",
                        "aPaperWithoutInterestLeavesTheLineOpen",
                        () -> new DebtInterestTest().aPaperWithoutInterestLeavesTheLineOpen()),
                new Planted(
                        "interest_usable",
                        "anOwnAmountInAnotherCurrencyIsNotCounted",
                        () -> new DebtInterestTest().anOwnAmountInAnotherCurrencyIsNotCounted()));
    }

    private static List<Planted> five() {
        return List.of(
                new Planted(
                        "import",
                        "theInterestOfAnImportHasTheNoteOfTheDebt",
                        () -> new DebtInterestTest().theInterestOfAnImportHasTheNoteOfTheDebt()),
                new Planted(
                        "twice",
                        "theDebtsOfOneBankOnTwoPapersAreAQuestion",
                        () -> new AssetTwiceTest().theDebtsOfOneBankOnTwoPapersAreAQuestion()));
    }
}
