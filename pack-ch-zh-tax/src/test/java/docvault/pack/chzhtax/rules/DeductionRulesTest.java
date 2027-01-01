package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Step;
import docvault.pack.api.ValueType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04: the rules C21 and C22. Source: guide of the canton for 2026, page 16, numbers 16.3 and
 * 16.5, and ZStB 30.1, part D.
 */
@Covers({"FR-80", "FR-81"})
class DeductionRulesTest {

    private static final String COSTS = "deductions.283.state";
    private static final String PARTY = "deductions.284.state";
    private static final String PARTY_FEDERAL = "deductions.284.federal";

    private static final String BANK = "bank_tax_statement";

    private static final List<String> COST_LINES = List.of(COSTS, "deductions.283.federal");

    private static AssetYear statement(String kind, String... values) {
        return AssetYear.couple().says("asset_cost_kind", kind).paper(BANK, values);
    }

    private static DocumentFact receipt(String name, UUID person, String kind, String amount) {
        return new TestPaper(name, "donation_receipt", person)
                .issuer("TEST-party")
                .francs("amount", amount)
                .word("date", ValueType.DATE, "2026-01-" + name)
                .word("receiver_kind", ValueType.TEXT, kind)
                .build();
    }

    private static AssetYear donation(String amount) {
        return AssetYear.couple().document(receipt("01", TestYear.PRIMARY, "PARTY", amount));
    }

    private static AssetYear single() {
        return new AssetYear()
                .person(TestYear.PRIMARY, "PRIMARY", 1970)
                .says("person1", TestYear.PRIMARY.toString());
    }

    /** 3 per mille of 166000 is 498.00, of 1999833 is 5999.499, of 1999834 is 5999.502. */
    @ParameterizedTest
    @CsvSource({
        "0.00, 0",
        "166000, 498",
        "1999833, 5999",
        "1999834, 6000",
        "2000000, 6000",
        "9000000, 6000"
    })
    void theFlatAmountHasALimit(String securities, String amount) {
        for (String line : COST_LINES) {
            assertReady(statement("FLAT", "securities_value=" + securities), line, amount);
        }
    }

    /** The limit is for all statements together. */
    @Test
    void twoBanksHaveOneLimit() {
        AssetYear year =
                statement("FLAT", "securities_value=1500000")
                        .paper(BANK, "securities_value=1500000");

        assertReady(year, COSTS, "6000");
    }

    /** 3 per mille of 100000 is 300. The costs are 250.50, and one of them can be the total. */
    @Test
    void theUserChoosesAndTheStepsShowBoth() {
        String[] values = {"securities_value=100000", "expense_item=200", "expense_item=50.50"};
        AssetYear flat = statement("FLAT", values);
        AssetYear actual = statement("ACTUAL", values);
        AssetYear one = statement("ACTUAL", "securities_value=100000", "expense_item=250.50");
        for (String line : COST_LINES) {
            assertReady(flat, line, "300");
            assertEquals("asset_costs_flat", flat.noteOf(line));
            assertEquals(
                    List.of("asset_cost_actual", "asset_cost_base", "asset_cost_flat", "round"),
                    operations(flat, line));

            assertReady(one, line, "251");
            assertEquals("asset_costs_actual", one.noteOf(line));
            assertDoubt(actual, line, "paper_twice");
            assertEquals("251", actual.amountOf(line));
            assertEquals(
                    List.of("asset_cost_base", "asset_cost_flat", "asset_cost_actual", "round"),
                    operations(actual, line));
        }
    }

    private static List<String> operations(AssetYear year, String line) {
        return year.guide().get(line).steps().stream().map(Step::operation).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"securities_value=100000", "expense_item=200"})
    void withoutAChoiceThereIsNoAmount(String value) {
        AssetYear year = AssetYear.couple().paper(BANK, value);

        assertDoubt(year, COSTS, "answer_missing");
        assertEquals("-", year.amountOf(COSTS));
        assertDoubt(year.says("asset_cost_kind", "BOTH"), COSTS, "answer_missing");
    }

    /** The total also holds bank balances, and they do not count. */
    @Test
    void theTotalOfTheStatementIsNotTheBase() {
        AssetYear year = statement("FLAT", "tax_value_total=100000");

        assertDoubt(year, COSTS, "pension_amount_unusable");
        assertEquals("-", year.amountOf(COSTS));
    }

    @Test
    void aStatementWithoutItsValueIsNotLeftOut() {
        AssetYear year =
                statement("FLAT", "securities_value=100000").paper(BANK, "expense_item=200");

        assertDoubt(year, COSTS, "pension_amount_unusable");
        assertEquals("-", year.amountOf(COSTS));
        assertReady(year.says("asset_cost_kind", "ACTUAL"), COSTS, "200");
    }

    @ParameterizedTest
    @CsvSource({
        "FLAT, securities_value=-0.01, pension_amount_unusable",
        "FLAT, securities_value=0.01 USD, pension_amount_unusable",
        "ACTUAL, expense_item=-0.01, pension_amount_unusable",
        "ACTUAL, expense_item=0.01 USD, pension_amount_unusable",
        "ACTUAL, securities_value=100000, pension_amount_unusable"
    })
    void anAmountThatNobodyCanUseGivesNone(String kind, String value, String note) {
        AssetYear year = statement(kind, value);

        assertDoubt(year, COSTS, note);
        assertEquals("-", year.amountOf(COSTS));
    }

    @Test
    void twoValuesOnOneStatementGiveNoAmount() {
        AssetYear year = statement("FLAT", "securities_value=100000", "securities_value=100000");

        assertDoubt(year, COSTS, "list_total_twice");
        assertEquals("-", year.amountOf(COSTS));
    }

    @Test
    void twoStatementsOfOneBankAreAQuestion() {
        for (String kind : List.of("FLAT", "ACTUAL")) {
            String[] values = {"securities_value=100000", "expense_item=200"};
            AssetYear same =
                    AssetYear.couple()
                            .says("asset_cost_kind", kind)
                            .issuer("TEST-bank")
                            .paper(BANK, values)
                            .paper(BANK, values);
            assertDoubt(same, COSTS, "paper_twice");
        }
        AssetYear different =
                AssetYear.couple()
                        .says("asset_cost_kind", "FLAT")
                        .issuer("TEST-bank")
                        .paper(BANK, "securities_value=100000", "client_last4=0001")
                        .paper(BANK, "securities_value=100000", "client_last4=0002");
        assertReady(different, COSTS, "600");
    }

    @Test
    void aChoiceThatLosesTheDeductionIsAQuestion() {
        AssetYear flat = statement("FLAT", "securities_value=0.00", "expense_item=200");
        assertDoubt(flat, COSTS, "asset_costs_zero");

        AssetYear actual = statement("ACTUAL", "securities_value=100000", "expense_item=0.00");
        assertDoubt(actual, COSTS, "asset_costs_zero");
    }

    /** A child under age has no own return, and an older one has. */
    @Test
    void aStatementOfAnOlderChildIsAQuestion() {
        for (int born : List.of(2008, 2009)) {
            AssetYear year =
                    AssetYear.couple()
                            .person(TestYear.CHILD, "CHILD", born)
                            .says("asset_cost_kind", "FLAT")
                            .paperOf(Optional.of(TestYear.CHILD), BANK, "securities_value=100000");
            if (born == 2009) {
                assertReady(year, COSTS, "300");
            } else {
                assertDoubt(year, COSTS, "list_other_owner");
                assertEquals("-", year.amountOf(COSTS));
            }
        }
    }

    @Test
    void anUncheckedValueKeepsTheCostsOpen() {
        AssetYear year = statement("FLAT", "securities_value=100000?");

        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(COSTS));
    }

    /** docs/spec/07, section 12: the two columns have different limits for a couple. */
    @ParameterizedTest
    @CsvSource({
        "10599.49, 10599, 10599",
        "10600, 10600, 10600",
        "10601, 10601, 10600",
        "20999, 20999, 10600",
        "21000, 21000, 10600",
        "21001, 21000, 10600"
    })
    void aCoupleHasItsLimits(String amount, String state, String federal) {
        assertReady(donation(amount), PARTY, state);
        assertReady(donation(amount), PARTY_FEDERAL, federal);
        assertEquals("party_donation", donation(amount).noteOf(PARTY));
    }

    @ParameterizedTest
    @CsvSource({
        "10499, 10499, 10499",
        "10500, 10500, 10500",
        "10501, 10500, 10501",
        "10601, 10500, 10600"
    })
    void aSinglePersonHasItsLimits(String amount, String state, String federal) {
        AssetYear year = single().document(receipt("01", TestYear.PRIMARY, "PARTY", amount));

        assertReady(year, PARTY, state);
        assertReady(year, PARTY_FEDERAL, federal);
    }

    @Test
    void aDonationToACharityIsNotInTheLine() {
        DocumentFact charity = receipt("02", TestYear.PRIMARY, "CHARITY", "500");

        assertEquals(GuideFieldState.EMPTY, AssetYear.couple().document(charity).stateOf(PARTY));
        assertReady(donation("100").document(charity), PARTY, "100");
    }

    @Test
    void aReceiptThatSaysNotEnoughGivesNoAmount() {
        TestPaper noKind =
                new TestPaper("kind", "donation_receipt", TestYear.PRIMARY).francs("amount", "100");
        TestPaper noAmount =
                new TestPaper("amount", "donation_receipt", TestYear.PRIMARY)
                        .word("receiver_kind", ValueType.TEXT, "PARTY");
        for (TestPaper paper : List.of(noKind, noAmount)) {
            AssetYear year = donation("100").document(paper.build());
            assertDoubt(year, PARTY, "answer_missing");
            assertEquals("-", year.amountOf(PARTY));
        }
    }

    @Test
    void aDonationThatDoesNotCountGivesNoAmount() {
        AssetYear child =
                AssetYear.couple()
                        .person(TestYear.CHILD, "CHILD", 2009)
                        .document(receipt("01", TestYear.CHILD, "PARTY", "100"));
        assertDoubt(child, PARTY, "list_other_owner");
        assertEquals("-", child.amountOf(PARTY));

        assertDoubt(donation("-0.01"), PARTY, "pension_amount_unusable");
        assertEquals("-", donation("-0.01").amountOf(PARTY));
    }

    @Test
    void twoReceiptsOfOnePartyAreAQuestion() {
        DocumentFact same =
                new TestPaper("again", "donation_receipt", TestYear.PRIMARY)
                        .issuer("TEST-party")
                        .francs("amount", "100")
                        .word("date", ValueType.DATE, "2026-01-01")
                        .word("receiver_kind", ValueType.TEXT, "PARTY")
                        .build();
        assertDoubt(donation("100").document(same), PARTY, "paper_twice");

        // The receipt of one day, and the one of the year.
        AssetYear later = donation("100").document(receipt("02", TestYear.PRIMARY, "PARTY", "100"));
        assertDoubt(later, PARTY, "paper_twice");
        assertEquals("200", later.amountOf(PARTY));

        DocumentFact other =
                new TestPaper("other", "donation_receipt", TestYear.PRIMARY)
                        .francs("amount", "100")
                        .word("date", ValueType.DATE, "2026-01-01")
                        .word("receiver_kind", ValueType.TEXT, "PARTY")
                        .build();
        assertReady(donation("100").document(other), PARTY, "200");
    }

    @Test
    void twoAmountsOnOneReceiptAreAQuestion() {
        DocumentFact two =
                new TestPaper("two", "donation_receipt", TestYear.PRIMARY)
                        .francs("amount", "100")
                        .francs("amount", "100")
                        .word("receiver_kind", ValueType.TEXT, "PARTY")
                        .build();

        assertDoubt(AssetYear.couple().document(two), PARTY, "paper_twice");
    }
}
