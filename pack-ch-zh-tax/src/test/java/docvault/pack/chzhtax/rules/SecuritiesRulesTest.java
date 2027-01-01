package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static docvault.pack.chzhtax.rules.AssetYear.interest;
import static docvault.pack.chzhtax.rules.AssetYear.statement;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-04: rules C04 and C33. The rounding is from form 340 of 2026, page 4, and from the guide of
 * 2026, page 34 (docs/spec/07, 18.1).
 */
@Covers("FR-52")
class SecuritiesRulesTest {

    private static final String INTEREST = "bank_interest_statement";
    private static final String TAX_VALUE = "securities.400";
    private static final String INCOME_A = "securities.539";
    private static final String INCOME_B = "securities.542";
    private static final String INCOME = "securities.150";
    private static final String CLAIM = "securities.540";

    private static List<String> operations(GuideField field) {
        return field.steps().stream().map(Step::operation).toList();
    }

    private static String number(Operand operand) {
        return operand.money().orElseThrow().amount().toPlainString();
    }

    /** The last two rows are the example of the canton. */
    @ParameterizedTest
    @CsvSource({
        "0.00, 0",
        "0.01, 0",
        "0.49, 0",
        "0.50, 1",
        "0.51, 1",
        "1.49, 1",
        "1.50, 2",
        "100.45, 100",
        "100.50, 101"
    })
    void theTaxValueIsRoundedHalfUpToFrancs(String exact, String francs) {
        AssetYear year = statement(exact, "0.00", "0.00", "0.00");

        assertReady(year, TAX_VALUE, francs);
        assertReady(year, "assets.400", francs);
        assertReady(
                AssetYear.couple()
                        .paper(
                                INTEREST,
                                "tax_value=" + exact,
                                "interest_gross=0.00",
                                "withholding_tax=0.00"),
                TAX_VALUE,
                francs);
    }

    @ParameterizedTest
    @CsvSource({
        "0.00, 0.00, 0, 0, 0",
        "0.49, 0.49, 0, 0, 0",
        "0.50, 0.49, 1, 0, 1",
        "0.49, 0.50, 0, 1, 1",
        "0.50, 0.50, 1, 1, 2"
    })
    void theIncomeHasTwoColumnsAndOneSum(
            String exactA, String exactB, String columnA, String columnB, String sum) {
        AssetYear year = statement("0.01", exactA, exactB, "0.00");

        assertReady(year, INCOME_A, columnA);
        assertReady(year, INCOME_B, columnB);
        assertReady(year, INCOME, sum);
        assertReady(year, "income.150", sum);
    }

    /** As on paper: the form has whole francs in each entry, and then it adds. */
    @Test
    void eachEntryIsRoundedBeforeTheSum() {
        AssetYear up =
                statement("0.50", "0.50", "0.50", "0.18")
                        .paper(
                                INTEREST,
                                "tax_value=0.50",
                                "interest_gross=0.50",
                                "withholding_tax=0.18");
        assertReady(up, TAX_VALUE, "2");
        assertReady(up, INCOME_A, "2");
        assertReady(up, INCOME_B, "1");
        assertReady(up, INCOME, "3");
        assertReady(up, CLAIM, "0.70");

        AssetYear down =
                statement("0.49", "0.00", "0.49", "0.00")
                        .paper(
                                INTEREST,
                                "tax_value=0.49",
                                "interest_gross=0.49",
                                "withholding_tax=0.00");
        assertReady(down, TAX_VALUE, "0");
        assertReady(down, INCOME_B, "0");
    }

    @Test
    void theTaxOnThePaperSendsTheInterestToItsColumn() {
        AssetYear taxed = interest("1.00", "0.35");
        assertReady(taxed, INCOME_A, "1");
        assertReady(taxed, CLAIM, "0.35");
        assertEquals("-", taxed.amountOf(INCOME_B));
        assertEquals(GuideFieldState.EMPTY, taxed.stateOf(INCOME_B));

        AssetYear untaxed = interest("1.00", "0.00");
        assertReady(untaxed, INCOME_B, "1");
        assertReady(untaxed, INCOME, "1");
        assertEquals(GuideFieldState.EMPTY, untaxed.stateOf(INCOME_A));
        assertEquals(GuideFieldState.EMPTY, untaxed.stateOf(CLAIM));
        assertEquals("-", untaxed.amountOf(CLAIM));
    }

    /** A wrong reading of 0 for the tax would send the interest to the other column. */
    @Test
    void anUncheckedTaxKeepsBothColumnsOpen() {
        for (String tax : List.of("0.00?", "0.35?")) {
            AssetYear year = interest("1.00", tax);
            for (String line : List.of(INCOME_A, INCOME_B, INCOME, CLAIM, "income.150")) {
                assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(line), line + " " + tax);
            }
        }
    }

    @Test
    void eachAccountHasItsOwnEntry() {
        AssetYear year =
                AssetYear.couple()
                        .paper(
                                INTEREST,
                                "tax_value@1=0.50",
                                "interest_gross@1=1.00",
                                "withholding_tax@1=0.35",
                                "tax_value@2=0.50",
                                "interest_gross@2=0.50",
                                "withholding_tax@2=0.00");

        assertEquals(
                List.of("1", "1"),
                year.list(ListColumn.TAX_VALUE).stream().map(AssetYear::digits).toList());
        assertReady(year, TAX_VALUE, "2");
        assertReady(year, INCOME_A, "1");
        assertReady(year, INCOME_B, "1");
        assertReady(year, CLAIM, "0.35");
    }

    /** Without rows the amounts of a paper are one entry, if they all go to one column. */
    @Test
    void amountsWithoutARowAreOneEntry() {
        AssetYear year =
                AssetYear.couple()
                        .paper(
                                INTEREST,
                                "tax_value=0.25",
                                "tax_value=0.25",
                                "interest_gross=0.25",
                                "interest_gross=0.25",
                                "withholding_tax=0.09",
                                "withholding_tax=0.09",
                                "account_last4=0001",
                                "account_last4=0002");
        assertReady(year, TAX_VALUE, "1");
        assertReady(year, INCOME_A, "1");

        for (String second : List.of("withholding_tax=0.00", "account_fees=0.01")) {
            AssetYear mixed =
                    AssetYear.couple()
                            .paper(
                                    INTEREST,
                                    "tax_value=0.01",
                                    "interest_gross=0.25",
                                    "interest_gross=0.25",
                                    "withholding_tax=0.09",
                                    second);
            assertDoubt(mixed, INCOME_A, "list_open");
            assertDoubt(mixed, INCOME_B, "list_open");
            assertEquals(
                    List.of("list_tax_unclear"),
                    mixed.list(ListColumn.INCOME_A).stream().map(AssetYear::note).toList());
        }
    }

    /** The guide shows each paper with its amounts, before the totals of the form. */
    @Test
    void eachPaperStandsBeforeTheTotals() {
        AssetYear year = statement("1.50", "1.00", "2.00", "0.35");
        String paper = TestYear.id("TEST-paper-0").toString().replace('-', '_');
        List<GuideField> section =
                new GuideBuilder(new Rules2026(), year.facts(), year.entries())
                        .sections().stream()
                                .filter(found -> found.id().equals("ch-zh-tax.sec.securities"))
                                .findFirst()
                                .orElseThrow()
                                .fields();

        assertEquals(
                List.of(
                        "tax_value." + paper,
                        "income_a." + paper,
                        "income_b." + paper,
                        "400",
                        "539",
                        "542",
                        "150",
                        "540"),
                section.stream()
                        .map(field -> field.id().replace("ch-zh-tax.line.securities.", ""))
                        .toList());
        GuideField first = section.getFirst();
        assertEquals(Optional.of("TEST-paper-0-issuer"), first.text());
        assertEquals("Steuerwert", first.originalName());
        assertEquals(
                List.of(TestYear.id("TEST-paper-0-0"), TestYear.id("TEST-paper-0-4")),
                first.valueIds());
    }

    @Test
    void theStepsHoldTheExactAndTheRoundedAmount() {
        AssetYear year = statement("0.50", "1.00", "0.00", "0.35");

        GuideField entry = year.list(ListColumn.TAX_VALUE).getFirst();
        assertEquals(List.of("round"), operations(entry));
        Step rounding = entry.steps().getFirst();
        assertEquals("0.50", number(rounding.operands().getFirst()));
        assertEquals("1", rounding.result().amount().toPlainString());

        GuideField total = year.guide().get(TAX_VALUE);
        assertEquals(List.of("sum"), operations(total));
        assertEquals(
                List.of(Optional.of(entry.id())),
                total.steps().getFirst().operands().stream().map(Operand::refId).toList());

        GuideField claim = year.guide().get(CLAIM);
        assertEquals(List.of("share_of_income_a", "round_to_five_rappen"), operations(claim));
        assertEquals(
                List.of(Optional.empty(), Optional.of("ch-zh-tax.2026.withholding_rate")),
                claim.steps().getFirst().operands().stream().map(Operand::constantId).toList());
        assertEquals(List.of("ch-zh-tax.src.zh_form_340_2026"), claim.sourceNeedIds());
    }
}
