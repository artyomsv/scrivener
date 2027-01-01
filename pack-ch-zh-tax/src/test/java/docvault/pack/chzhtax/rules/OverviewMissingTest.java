package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.section;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-02: a paper whose amount nobody read is counted (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewMissingTest {

    @Test
    void aSecondCertificateWithoutItsNetSalaryIsCounted() {
        DocumentFact read = salary("1").francs("net_salary", "0.01").build();
        Overview found = overview(read, salary("2").build());

        assertEquals(Map.of("income_work", new BigDecimal("0.01")), totals(found));
        assertEquals(1, found.uncheckedValues());
        assertEquals(1, section(found, "income_work").valueIds().size());
    }

    /** The number is the one of the sections that wait for the paper. */
    @ParameterizedTest
    @CsvSource({
        "salary_certificate, 1",
        "family_allowance, 1",
        "daily_allowance, 1",
        "pillar3a_certificate, 1",
        "pension_fund_purchase, 1",
        "childcare_statement, 1",
        "health_costs_overview, 1",
        "medical_bill, 1",
        "education_cost, 1",
        "donation_receipt, 1",
        "health_premiums, 1",
        "insurance_premium, 1",
        "life_insurance_value, 1",
        // Income and assets. Without an income, no claim is missing.
        "bank_interest_statement, 2",
        // The same. A statement without a word about debts has none.
        "bank_tax_statement, 2",
        "debt_statement, 2",
        // No section has an amount of it.
        "transport_pass, 0",
        "other, 0",
    })
    void aPaperWithoutAnyAmountIsCounted(String type, int count) {
        Overview found = overview(new TestPaper("1", type, TestYear.PRIMARY).build());

        assertEquals(Map.of(), totals(found));
        assertEquals(count, found.uncheckedValues());
    }

    @Test
    void oneOfTwoAmountsIsNotEnoughWhereThePaperMustHaveBoth() {
        Overview open = overview(paper("health_costs_overview", "not_covered").build());
        assertEquals(Map.of(), totals(open));
        assertEquals(1, open.uncheckedValues());
        assertTotal("deduction_health", paper("health_costs_overview", "own_share_total"));
        assertTotal("deduction_provision", paper("pillar3a_certificate", "paid_purchase"));
        assertTotal("insurance", paper("health_premiums", "premiums_accident"));
    }

    /** The whole paper waits, so each of its sections counts one. */
    @Test
    void aTaxStatementWaitsForEachOfItsTotals() {

        TestPaper statement = paper("bank_tax_statement", "tax_value_total");
        assertEquals(2, overview(statement.build()).uncheckedValues());
        assertEquals(2, overview(statement.francs("income_b", "0.01").build()).uncheckedValues());
        // Now only the claim is missing: the tax is on the income of column A.
        assertEquals(Map.of(), totals(overview(statement.build())));
        assertEquals(3, overview(statement.francs("income_a", "0.01").build()).uncheckedValues());
        assertEquals(
                0,
                overview(statement.francs("withholding_claim", "0.00").build()).uncheckedValues());
    }

    @Test
    void aDebtWithoutItsInterestIsCounted() {
        assertEquals(2, overview(paper("debt_statement", "debt").build()).uncheckedValues());

        TestPaper statement =
                paper("bank_tax_statement", "debt_total")
                        .francs("tax_value_total", "0.00")
                        .francs("income_a", "0.00")
                        .francs("income_b", "0.00");
        // Income, assets, debts and their interest
        assertEquals(4, overview(statement.build()).uncheckedValues());
        assertEquals(
                0, overview(statement.francs("debt_interest", "0.00").build()).uncheckedValues());
    }

    /** A checked word sends it to another place, so nothing is missing here. */
    @Test
    void aPaperOutsideTheSectionIsNotCounted() {
        DocumentFact listed =
                new TestPaper("1", "medical_bill", TestYear.PRIMARY)
                        .word("in_insurer_overview", ValueType.YES_NO, "true")
                        .build();
        DocumentFact withTheSalary =
                new TestPaper("2", "family_allowance", TestYear.PRIMARY)
                        .word("paid_directly", ValueType.YES_NO, "false")
                        .build();

        assertEquals(0, overview(listed, withTheSalary).uncheckedValues());
    }

    private static void assertTotal(String section, TestPaper paper) {
        Overview found = overview(paper.build());
        assertEquals(Map.of(section, new BigDecimal("0.01")), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static TestPaper paper(String type, String field) {
        return new TestPaper("1", type, TestYear.PRIMARY).francs(field, "0.01");
    }

    private static TestPaper salary(String name) {
        return new TestPaper(name, "salary_certificate", TestYear.PRIMARY);
    }
}
