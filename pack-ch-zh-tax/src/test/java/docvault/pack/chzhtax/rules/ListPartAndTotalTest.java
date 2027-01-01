package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-04: a list of accounts, debts or insurances, or the costs of a bank, with a part beside its
 * total (docs/spec/07, section 11, "One paper, two amounts"). The rules C04, C13, C21, C33, C34.
 */
@Covers({"FR-80", "FR-81"})
class ListPartAndTotalTest {

    private static final String TWICE = "paper_twice";
    private static final String DEBTS = "debt_statement";
    private static final String ACCOUNTS = "bank_interest_statement";
    private static final String INSURANCES = "life_insurance_value";

    private static AssetYear paper(String type, String values) {
        return AssetYear.couple().paper(type, values.split(" "));
    }

    private static List<String> notes(AssetYear year, ListColumn column) {
        return year.list(column).stream().map(AssetYear::note).toList();
    }

    /** Both amounts stay in the sum, and a person must look at it. */
    private static void assertAsks(AssetYear year, ListColumn column, String line) {
        assertEquals(List.of(TWICE), notes(year, column));
        GuideField entry = year.list(column).getFirst();
        assertEquals("0.02", entry.steps().getFirst().result().amount().toPlainString());
        assertEquals(GuideFieldState.NEEDS_CHECK, entry.state());
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf(line), line);
    }

    @ParameterizedTest
    @CsvSource({
        "debt_statement, debt, DEBT, debts.3200",
        "debt_statement, interest, DEBT_INTEREST, debts.3201",
        "bank_interest_statement, tax_value, TAX_VALUE, securities.400",
        "life_insurance_value, tax_value, INSURANCE, assets.406"
    })
    void twoAmountsWithoutRowsAsk(String type, String field, ListColumn column, String line) {
        assertAsks(paper(type, field + "=0.01 " + field + "=0.01"), column, line);
    }

    /** The tax sends the interest to one column. The other one has nothing to ask. */
    @Test
    void twoInterestsWithoutRowsAsk() {
        String interest = "tax_value=0.01 interest_gross=0.01 interest_gross=0.01 ";
        AssetYear taxed = paper(ACCOUNTS, interest + "withholding_tax=0.01 withholding_tax=0.01");
        assertAsks(taxed, ListColumn.INCOME_A, "securities.539");
        assertEquals(GuideFieldState.EMPTY, taxed.stateOf("securities.542"));

        AssetYear free = paper(ACCOUNTS, interest + "withholding_tax=0.00 withholding_tax=0.00");
        assertAsks(free, ListColumn.INCOME_B, "securities.542");
        assertEquals(GuideFieldState.EMPTY, free.stateOf("securities.539"));
    }

    /** One number for two amounts does not say whose it is, and two equal ones are one thing. */
    @ParameterizedTest
    @CsvSource({
        "life_insurance_value, start_year=1970, INSURANCE, assets.406",
        "life_insurance_value, start_year=1970 end_year=1970, INSURANCE, assets.406",
        "life_insurance_value, start_year=1970 start_year=1970, INSURANCE, assets.406",
        "life_insurance_value, start_year=1970 start_year=1971?, INSURANCE, assets.406",
        "bank_interest_statement, account_last4=0001, TAX_VALUE, securities.400"
    })
    void tooFewNumbersAsk(String type, String numbers, ListColumn column, String line) {
        assertAsks(paper(type, "tax_value=0.01 tax_value=0.01 " + numbers), column, line);
    }

    /** The third amount can be the total of the two with a number. */
    @Test
    void threeAmountsWithTwoCheckedNumbersAsk() {
        String three = "tax_value=0.01 tax_value=0.01 tax_value=0.01 ";
        AssetYear insurances = paper(INSURANCES, three + "start_year=1970 start_year=1971");
        assertEquals(List.of(TWICE), notes(insurances, ListColumn.INSURANCE));
        assertEquals(GuideFieldState.NEEDS_CHECK, insurances.stateOf("assets.406"));

        AssetYear accounts = paper(ACCOUNTS, three + "account_last4=0001 account_last4=0002");
        assertEquals(List.of(TWICE), notes(accounts, ListColumn.TAX_VALUE));
        assertEquals(GuideFieldState.NEEDS_CHECK, accounts.stateOf("securities.400"));
    }

    @Test
    void amountsOfZeroAloneAreNoQuestionOnAList() {
        AssetYear debts = paper(DEBTS, "debt=0.00 debt=0.00 interest=0.00 interest=0.00");
        assertEquals(List.of(""), notes(debts, ListColumn.DEBT));
        assertEquals(List.of(""), notes(debts, ListColumn.DEBT_INTEREST));

        AssetYear insurances = paper(INSURANCES, "tax_value=0.00 tax_value=0.00");
        assertEquals(List.of(""), notes(insurances, ListColumn.INSURANCE));
    }

    /** Two names are two amounts. One without a name can be the total of both persons. */
    @Test
    void aListAsksUntilEachAmountHasANameOrANumber() {
        for (UUID first : Arrays.asList(TestYear.PRIMARY, null)) {
            AssetYear year = AssetYear.couple();
            year.document(
                    new TestPaper("1", DEBTS, TestYear.PRIMARY)
                            .francs("debt", "0.01", first)
                            .francs("debt", "0.01", TestYear.PARTNER)
                            .francs("interest", "0.01")
                            .build());
            assertEquals(List.of(first == null ? TWICE : ""), notes(year, ListColumn.DEBT));
        }
    }

    /** The list names each thing, so nothing is asked. */
    @Test
    void aCheckedNumberOrARowForEachThingIsNoQuestion() {
        for (String years : List.of("start_year=1970 start_year=1971", "end_year=1 end_year=2")) {
            AssetYear year = paper(INSURANCES, "tax_value=0.01 tax_value=0.01 " + years);
            AssetYear.assertReady(year, "assets.406", "0");
            assertEquals(List.of(""), notes(year, ListColumn.INSURANCE));
        }
        String numbers = "account_last4=0001 account_last4=0002";
        AssetYear accounts = paper(ACCOUNTS, "tax_value=0.01 tax_value=0.01 " + numbers);
        assertEquals(List.of("bank_account"), notes(accounts, ListColumn.TAX_VALUE));

        AssetYear debts = paper(DEBTS, "debt@1=0.01 interest@1=0.01 debt@2=0.01 interest@2=0.01");
        AssetYear.assertReady(debts, "debts.3200", "0");
        AssetYear.assertReady(debts, "debts.3201", "0");
        assertEquals(List.of("", ""), notes(debts, ListColumn.DEBT));
    }

    /** A total stands in no row, and it is no third debt. */
    @Test
    void anAmountWithoutARowBesideRowsAsks() {
        AssetYear year = paper(DEBTS, "debt@1=0.01 debt@2=0.01 debt=0.01 interest@1=0.01");
        assertEquals(1, notes(year, ListColumn.DEBT).stream().filter(TWICE::equals).count());
        assertEquals(GuideFieldState.NEEDS_CHECK, year.stateOf("debts.3200"));

        AssetYear row = paper(DEBTS, "debt@1=0.01 debt@1=0.01 interest@1=0.01");
        assertAsks(row, ListColumn.DEBT, "debts.3200");
    }

    /** One debt with its interest has one amount of each field. */
    @Test
    void oneAmountOfEachFieldIsNoQuestion() {
        AssetYear year = paper(DEBTS, "debt=0.01 interest=0.01");
        AssetYear.assertReady(year, "debts.3200", "0");
        AssetYear.assertReady(year, "debts.3201", "0");
    }

    @Test
    void twoCostsOfABankAsk() {
        for (String line : List.of("deductions.283.state", "deductions.283.federal")) {
            AssetYear actual = costs("ACTUAL");
            AssetYear.assertDoubt(actual, line, TWICE);
            assertEquals("0", actual.amountOf(line));
            assertEquals(
                    List.of("0.02"),
                    actual.guide().get(line).steps().stream()
                            .filter(step -> step.operation().equals("asset_cost_actual"))
                            .map(step -> step.result().amount().toPlainString())
                            .toList());
        }
    }

    @Test
    void theCostsOfABankAskUntilEachAmountHasAName() {
        for (UUID first : Arrays.asList(TestYear.PRIMARY, null)) {
            AssetYear year = AssetYear.couple().says("asset_cost_kind", "ACTUAL");
            year.document(
                    new TestPaper("1", "bank_tax_statement", TestYear.PRIMARY)
                            .francs("securities_value", "0.01")
                            .francs("expense_item", "0.01", first)
                            .francs("expense_item", "0.01", TestYear.PARTNER)
                            .build());
            String note = first == null ? TWICE : "asset_costs_zero";
            assertEquals(note, year.noteOf("deductions.283.state"));
        }
    }

    /** The flat amount does not use the costs. */
    @Test
    void theFlatAmountDoesNotAskAboutTheCosts() {
        assertEquals("asset_costs_zero", costs("FLAT").noteOf("deductions.283.state"));
    }

    private static AssetYear costs(String kind) {
        String values = "securities_value=0.01 expense_item=0.01 expense_item=0.01";
        return paper("bank_tax_statement", values).says("asset_cost_kind", kind);
    }
}
