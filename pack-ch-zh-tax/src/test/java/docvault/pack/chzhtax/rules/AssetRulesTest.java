package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Step;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-04: rules C33 to C35. */
@Covers("FR-52")
class AssetRulesTest {

    @Test
    void aLifeInsuranceIsCountedOnceAndOnlyInLine406() {
        AssetYear year =
                AssetYear.couple()
                        .paper("life_insurance_value", "tax_value=0.50")
                        .paper(
                                "bank_interest_statement",
                                "tax_value=1.50",
                                "interest_gross=0.00",
                                "withholding_tax=0.00");

        assertReady(year, "assets.406", "1");
        assertReady(year, "assets.400", "2");
        assertReady(year, "assets.460", "3");
        assertEquals(1, year.list(ListColumn.INSURANCE).size());

        AssetYear alone = AssetYear.couple().paper("life_insurance_value", "tax_value=0.50");
        assertEquals(GuideFieldState.EMPTY, alone.stateOf("assets.400"));
        assertReady(alone, "assets.460", "1");
    }

    @ParameterizedTest
    @CsvSource({"0.00, 0", "0.01, 0", "0.49, 0", "0.50, 1", "1.49, 1", "1.50, 2"})
    void anOwnAmountForAnAssetIsRounded(String exact, String francs) {
        Map<String, String> lines =
                Map.of(
                        "cash_and_metals", "assets.404",
                        "vehicle_value", "assets.412",
                        "other_assets", "assets.416");
        lines.forEach((entry, line) -> {
            AssetYear year = AssetYear.couple().amount(entry, exact);
            assertReady(year, line, francs);
            assertReady(year, "assets.460", francs);
            Step step = year.guide().get(line).steps().getFirst();
            assertEquals(
                    exact,
                    step.operands().getFirst().money().orElseThrow().amount().toPlainString());
        });
    }

    @Test
    void anOwnAssetInAnotherFormIsADoubt() {
        assertDoubt(
                AssetYear.couple().amount("vehicle_value", "0.01", "EUR"),
                "assets.412",
                "list_not_francs");
        assertDoubt(
                AssetYear.couple().amount("vehicle_value", "-0.01"), "assets.412", "list_negative");
        assertDoubt(
                AssetYear.couple().amount("line_421", "0.01", "EUR"),
                "assets.460",
                "list_not_francs");
    }

    @ParameterizedTest
    @CsvSource({"0.49, 0", "0.50, 1", "1.49, 1", "1.50, 2"})
    void theDebtsAreRoundedAndTakenOff(String exact, String francs) {
        AssetYear year =
                AssetYear.couple()
                        .amount("cash_and_metals", "2.00")
                        .paper("debt_statement", "debt=" + exact, "interest=0.01");

        assertReady(year, "debts.3200", francs);
        assertReady(year, "assets.470", francs);
        assertReady(year, "assets.460", "2");
        assertReady(year, "assets.490", String.valueOf(2 - Integer.parseInt(francs)));
    }

    @Test
    void theDebtsOfStatementsAndOfRowsAreAdded() {
        AssetYear year =
                AssetYear.couple()
                        .amount("cash_and_metals", "10.00")
                        .paper(
                                "bank_tax_statement",
                                "tax_value_total=0.00",
                                "income_a=0.00",
                                "income_b=0.00",
                                "debt_total=0.50",
                                "debt_interest=0.00")
                        .paper(
                                "debt_statement",
                                "debt@1=0.50",
                                "interest@1=0.01",
                                "debt@2=0.50",
                                "interest@2=0.01");

        assertEquals(3, year.list(ListColumn.DEBT).size());
        assertReady(year, "assets.470", "3");
        assertReady(year, "assets.490", "7");
    }

    /** The totals of the form are the sum of whole francs. */
    @Test
    void anOwnAmountWithRappenIsRoundedInTheTotal() {
        AssetYear year = AssetYear.couple().amount("line_421", "0.50").amount("line_414", "0.50");

        assertReady(year, "assets.421", "0.50");
        assertReady(year, "assets.460", "2");
        assertEquals(
                List.of("round_to_francs", "round_to_francs", "add_amounts"),
                year.guide().get("assets.460").steps().stream().map(Step::operation).toList());

        AssetYear debts = AssetYear.couple().amount("line_421", "2.00").amount("line_470", "0.50");
        assertReady(debts, "assets.490", "1");
    }

    /** Rule 10.4: nobody knows if this is all, so it is no total. */
    @ParameterizedTest
    @ValueSource(strings = {"complete_assets", "full_year_zurich"})
    void withoutTheAnswerNoTotalIsReady(String entry) {
        AssetYear both =
                AssetYear.couple()
                        .amount("cash_and_metals", "2.00")
                        .paper("debt_statement", "debt=1.00", "interest=0.01")
                        .without(entry);
        assertDoubt(both, "assets.460", "answer_missing");
        assertDoubt(both, "assets.490", "answer_missing");
        assertDoubt(both.says(entry, "TEST-text"), "assets.490", "answer_missing");
        assertReady(both.says(entry, "YES"), "assets.490", "1");

        // With debts alone, line 460 is empty and asks nothing.
        AssetYear debts =
                AssetYear.couple()
                        .paper("debt_statement", "debt=0.01", "interest=0.01")
                        .without(entry);
        assertDoubt(debts, "assets.490", "answer_missing");
    }

    @Test
    void debtsAloneGiveNoAmountUntilTheUserSaysThatThisIsAll() {
        AssetYear year =
                AssetYear.couple()
                        .paper("debt_statement", "debt=1.00", "interest=0.01")
                        .without("complete_assets");
        assertEquals("-", year.amountOf("assets.490"));

        year.says("complete_assets", "YES");
        assertEquals("-1", year.amountOf("assets.490"));
        assertDoubt(year, "assets.490", "debts_above_assets");
        assertEquals(GuideFieldState.EMPTY, year.stateOf("assets.460"));
    }

    /** A total without the open part would look complete. */
    @Test
    void aTotalWithAnOpenPartHasNoAmount() {
        AssetYear year =
                AssetYear.couple()
                        .amount("cash_and_metals", "1.00")
                        .paper("life_insurance_value")
                        .paper("debt_statement", "debt=1.00", "interest=0.01");
        for (String line : List.of("assets.460", "assets.490")) {
            assertDoubt(year, line, "list_open");
            assertEquals("-", year.amountOf(line), line);
        }

        AssetYear debts =
                AssetYear.couple().amount("cash_and_metals", "1.00").paper("debt_statement");
        assertReady(debts, "assets.460", "1");
        assertEquals("-", debts.amountOf("assets.490"));

        AssetYear income =
                AssetYear.couple()
                        .amount("line_539", "1.00")
                        .paper("bank_interest_statement", "interest_gross=1.00");
        for (String line : List.of("securities.150", "income.150")) {
            assertDoubt(income, line, "list_open");
            assertEquals("-", income.amountOf(line), line);
        }
    }

    /** A paper that the pack does not support opens its line, and so the totals. */
    @Test
    void anOpenLineKeepsTheTotalsFromReady() {
        AssetYear year = AssetYear.couple().amount("cash_and_metals", "1.00");
        assertReady(year, "assets.490", "1");

        year.paper("unsupported_tax_paper");
        assertEquals(GuideFieldState.NOT_SUPPORTED, year.stateOf("assets.421"));
        for (String total : List.of("assets.460", "assets.490")) {
            assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(total));
            assertEquals("-", year.amountOf(total));
        }
    }
}
