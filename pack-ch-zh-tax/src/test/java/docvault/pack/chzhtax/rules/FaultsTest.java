package docvault.pack.chzhtax.rules;

import docvault.arch.Covers;
import java.util.List;
import java.util.Optional;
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

    private record Planted(String fault, Executable test) {}

    @TestFactory
    Stream<DynamicTest> eachFaultIsFound() {
        return Stream.concat(first().stream(), second().stream())
                .map(planted -> DynamicTest.dynamicTest(planted.fault(), () -> run(planted)));
    }

    private static void run(Planted planted) throws Throwable {
        Fault.NOW.set(Optional.of(planted.fault()));
        try {
            planted.test().execute();
        } finally {
            Fault.NOW.remove();
        }
    }

    private static List<Planted> first() {
        return List.of(
                new Planted(
                        "fund_missing",
                        () -> new PensionPapersTest().aCertificateWithoutItsAmountIsNotLeftOut()),
                new Planted(
                        "unchecked_number",
                        () ->
                                new AssetTwiceTest()
                                        .onlyTwoCheckedNumbersMakeTwoAccounts(
                                                "bank_tax_statement",
                                                "client_last4=0001",
                                                "client_last4=0002?",
                                                true)),
                new Planted(
                        "child_part",
                        () -> new PremiumExtraTest().aChildWithoutADeductionDoesNotCount()),
                new Planted(
                        "part_note",
                        () ->
                                new PremiumExtraTest()
                                        .aChildOutsideTheHouseholdCountsByItsDeduction()),
                new Planted(
                        "own_interest",
                        () -> new PremiumDoubtsTest().anOwnIncomeCanHoldAnInterestToo("line_542")),
                new Planted(
                        "reduction_twice",
                        () -> new PremiumTwiceTest().oneReductionOnTwoPapersIsAQuestion()),
                new Planted(
                        "reduction_two_amounts",
                        () -> new PremiumTwiceTest().twoReductionsOnOnePaperAreAQuestion()),
                new Planted(
                        "premium_two_amounts",
                        () ->
                                new PremiumTwiceTest()
                                        .twoAmountsForOnePersonOnOnePaperAreAQuestion(
                                                "health_premiums",
                                                "premiums_health",
                                                "premiums.601")),
                new Planted(
                        "interest_two_amounts",
                        () ->
                                new PremiumTwiceTest()
                                        .twoAmountsForOnePersonOnOnePaperAreAQuestion(
                                                "bank_tax_statement",
                                                "savings_interest",
                                                "premiums.604")),
                new Planted(
                        "sum_parts", () -> new AssetRulesTest().aTotalWithAnOpenPartHasNoAmount()),
                new Planted(
                        "taxable_parts",
                        () -> new AssetRulesTest().aTotalWithAnOpenPartHasNoAmount()),
                new Planted(
                        "ticket_always",
                        () -> new TravelDoubtsTest().aTicketWithoutItsCostAsksForTheWayOfTravel()),
                new Planted(
                        "paper_of_the_other",
                        () -> new TravelDoubtsTest().aTicketWithoutItsCostAsksForTheWayOfTravel()),
                new Planted(
                        "childcare_always",
                        () ->
                                new ChildcarePapersTest()
                                        .aFactThatIsMissingOrDoesNotFitIsAQuestion()),
                new Planted(
                        "foreign_certificate",
                        () -> new PensionPapersTest().aCertificateOfAnotherPersonCountsForNobody()),
                new Planted(
                        "foreign_ticket",
                        () -> new TravelDoubtsTest().aTicketOfAnotherPersonIsAQuestion()));
    }

    private static List<Planted> second() {
        return List.of(
                new Planted(
                        "foreign_note",
                        () -> new TravelDoubtsTest().aTicketOfAnotherPersonIsAQuestion()),
                new Planted(
                        "travel_part",
                        () -> new TravelDoubtsTest().aTotalWithAnOpenPartHasNoAmount()),
                new Planted(
                        "pillar_part",
                        () -> new PensionPapersTest().aCertificateOfAnotherPersonCountsForNobody()),
                new Planted(
                        "purchase_part",
                        () -> new PensionPapersTest().aCertificateOfAnotherPersonCountsForNobody()),
                new Planted(
                        "certificate_two_amounts",
                        () -> new PensionPapersTest().twoAmountsOnOneCertificateAreAQuestion()),
                new Planted(
                        "purchase_two_years",
                        () -> new PensionPapersTest().twoAmountsOnOneCertificateAreAQuestion()),
                new Planted(
                        "fund_salary",
                        () -> new PensionPapersTest().aPurchaseAgainstTheAnswerIsFound()),
                new Planted(
                        "fund_paper",
                        () -> new PensionPapersTest().aPurchaseAgainstTheAnswerIsFound()),
                new Planted(
                        "fund_empty",
                        () -> new PensionPapersTest().aPurchaseAgainstTheAnswerIsFound()),
                new Planted(
                        "fund_own",
                        () -> new PensionPapersTest().aPurchaseAgainstTheAnswerIsFound()),
                new Planted(
                        "fund_of_the_other",
                        () -> new PensionPapersTest().aPurchaseAgainstTheAnswerIsFound()),
                new Planted(
                        "short_name",
                        () -> new IssuerNameTest().aShortNameDoesNotHideADoublePaper()),
                new Planted(
                        "word_form",
                        () ->
                                new IssuerNameTest()
                                        .twoSpellingsCanBeOneIssuer(
                                                "Kantonalbank Tèstürich",
                                                "Testurcher Kantonalbank",
                                                true)),
                new Planted(
                        "other_order",
                        () ->
                                new IssuerNameTest()
                                        .twoSpellingsCanBeOneIssuer(
                                                "Bank TEST", "TEST-bank", true)),
                new Planted(
                        "bill_reimbursed",
                        () -> new MedicalBillTest().aBillWithoutTheReimbursedAmountIsAQuestion()),
                new Planted(
                        "bill_total",
                        () -> new MedicalBillTest().aBillWithoutTheReimbursedAmountIsAQuestion()),
                new Planted(
                        "row_amount", () -> new AttachmentRowsTest().whatIsNotThereIsNotZero()));
    }
}
