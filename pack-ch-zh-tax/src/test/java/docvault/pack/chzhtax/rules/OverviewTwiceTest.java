package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.section;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-02: no section adds the same money twice in silence (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewTwiceTest {

    private static final String BANK = "TEST bank";

    /** The tax statement of a bank holds its accounts too. */
    @Test
    void theTaxStatementAndTheInterestStatementOfOneBankAreOpen() {
        Overview found = overview(taxStatement(BANK), account("2", BANK, "TEST-1"));

        assertEquals(Map.of(), totals(found));
        // Two papers in each of the sections income_assets, assets and withholding_claim
        assertEquals(6, found.uncheckedValues());
        assertEquals(3, section(found, "income_assets").valueIds().size());
        assertEquals(2, section(found, "assets").valueIds().size());
        assertEquals(2, section(found, "withholding_claim").valueIds().size());
    }

    @Test
    void theStatementsOfTwoBanksCountBoth() {
        Overview found = overview(taxStatement("TEST aaa"), account("2", "TEST bbb", "TEST-1"));

        assertEquals(
                Map.of(
                        "income_assets", new BigDecimal("0.03"),
                        "assets", new BigDecimal("0.02"),
                        "withholding_claim", new BigDecimal("0.02")),
                totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    @Test
    void theDebtsOfOneBankOnTwoPapersAreOpen() {
        DocumentFact loan =
                new TestPaper("loan", "debt_statement", TestYear.PRIMARY)
                        .issuer(BANK)
                        .francs("debt", "0.01")
                        .francs("interest", "0.01")
                        .build();
        TestPaper statement =
                new TestPaper("1", "bank_tax_statement", TestYear.PRIMARY)
                        .issuer(BANK)
                        .francs("income_a", "0.00")
                        .francs("income_b", "0.00")
                        .francs("tax_value_total", "0.00");
        Overview without = overview(loan, statement.build());
        assertEquals(new BigDecimal("0.01"), totals(without).get("debts"));
        assertEquals(new BigDecimal("0.01"), totals(without).get("debt_interest"));
        assertEquals(0, without.uncheckedValues());

        DocumentFact withDebts =
                statement.francs("debt_total", "0.01").francs("debt_interest", "0.01").build();
        Overview found = overview(loan, withDebts);
        assertEquals(Map.of(), totals(found));
        // Two sections of the loan, and four of the statement
        assertEquals(6, found.uncheckedValues());
    }

    /** Only checked numbers can say it, because a wrong reading must not hide a double paper. */
    @Test
    void twoAccountsOfOneBankCountBoth() {
        DocumentFact first = account("1", BANK, "TEST-1");
        DocumentFact second = account("2", BANK, "TEST-2");
        Overview found = overview(first, second);
        assertEquals(new BigDecimal("0.02"), totals(found).get("assets"));
        assertEquals(new BigDecimal("0.02"), totals(found).get("income_assets"));
        assertEquals(0, found.uncheckedValues());

        for (DocumentFact other :
                List.of(
                        account("2", BANK, "TEST-1"),
                        OverviewPapers.unchecked(second, "account_last4"))) {
            Overview open = overview(first, other);
            assertEquals(Map.of(), totals(open));
            assertEquals(6, open.uncheckedValues());
        }
    }

    /** For example a certificate of the year and the bill of one month. */
    @ParameterizedTest
    @CsvSource({
        "salary_certificate, net_salary, income_work, true",
        "childcare_statement, costs_total, deduction_children, false",
        "health_costs_overview, own_share_total, deduction_health, true",
        "health_premiums, premiums_health, insurance, true",
        "insurance_premium, amount, insurance, false",
        "donation_receipt, amount, deduction_other, false",
        "pillar3a_certificate, paid_ordinary, deduction_provision, true",
        "pension_fund_purchase, amount, deduction_provision, true",
        "life_insurance_value, tax_value, assets, false",
    })
    void twoPapersOfOneTypeAndOneIssuerAreOpen(
            String type, String field, String section, boolean isOfOnePerson) {
        DocumentFact first = paper("1", type, field, "TEST aaa", TestYear.PRIMARY);
        Overview open = overview(first, paper("2", type, field, "TEST aaa", TestYear.PRIMARY));
        assertEquals(Map.of(), totals(open));
        assertEquals(2, open.uncheckedValues());
        assertEquals(2, section(open, section).valueIds().size());

        Map<String, BigDecimal> sum = Map.of(section, new BigDecimal("0.02"));
        Overview both = overview(first, paper("2", type, field, "TEST bbb", TestYear.PRIMARY));
        assertEquals(sum, totals(both));
        assertEquals(0, both.uncheckedValues());

        // What two persons can have together is open on the papers of both.
        Overview couple = overview(first, paper("2", type, field, "TEST aaa", TestYear.PARTNER));
        assertEquals(isOfOnePerson ? sum : Map.of(), totals(couple));
        assertEquals(isOfOnePerson ? 0 : 2, couple.uncheckedValues());
    }

    /** A copy for each of two persons is one bill. Without a number, the persons decide. */
    @Test
    void oneNumberIsOneThingForTwoPersons() {
        DocumentFact first = premium("1", TestYear.PRIMARY, "TEST-1");
        DocumentFact copy = premium("2", TestYear.PARTNER, "TEST-1");
        // Two equal numbers are a hint, also if nobody checked them.
        for (DocumentFact same : List.of(copy, OverviewPapers.unchecked(copy, "invoice_number"))) {
            assertEquals(Map.of(), totals(overview(first, same)));
            assertEquals(2, overview(first, same).uncheckedValues());
        }

        DocumentFact other = premium("2", TestYear.PARTNER, "TEST-2");
        for (DocumentFact two : List.of(other, OverviewPapers.unchecked(other, "invoice_number"))) {
            assertEquals(Map.of("insurance", new BigDecimal("0.02")), totals(overview(first, two)));
            assertEquals(0, overview(first, two).uncheckedValues());
        }
    }

    @Test
    void twoBillsWithTwoCheckedNumbersCountBoth() {
        DocumentFact first = bill("1", "TEST-1");
        DocumentFact second = bill("2", "TEST-2");
        assertEquals(Map.of("insurance", new BigDecimal("0.02")), totals(overview(first, second)));

        for (DocumentFact other :
                List.of(bill("2", "TEST-1"), OverviewPapers.unchecked(second, "invoice_number"))) {
            assertEquals(Map.of(), totals(overview(first, other)));
            assertEquals(2, overview(first, other).uncheckedValues());
        }
    }

    /** The certificate of the year can hold the bill, whatever premium was read of it. */
    @Test
    void aBillAndTheCertificateOfOneInsurerAreOpen() {
        DocumentFact bill = bill("1", "TEST-1");
        for (String field : List.of("premiums_accident", "premiums_health")) {
            Overview found =
                    overview(
                            bill,
                            paper("2", "health_premiums", field, "TEST insurer", TestYear.PARTNER));
            assertEquals(Map.of(), totals(found));
            assertEquals(2, found.uncheckedValues());

            Overview two =
                    overview(
                            bill,
                            paper("2", "health_premiums", field, "TEST bbb", TestYear.PRIMARY));
            assertEquals(Map.of("insurance", new BigDecimal("0.02")), totals(two));
            assertEquals(0, two.uncheckedValues());
        }
    }

    @Test
    void twoJobsAtOneEmployerCountOnlyWithoutACommonDay() {
        DocumentFact first = job("1", "1970-01-01", "1970-06-30");

        assertEquals(
                Map.of("income_work", new BigDecimal("0.02")),
                totals(in1970(first, job("2", "1970-07-01", "1970-12-31"))));
        for (DocumentFact other :
                List.of(
                        job("2", "1970-01-01", "1970-12-31"),
                        job("2", "1970-06-30", "1970-12-31"),
                        OverviewPapers.unchecked(
                                job("2", "1970-07-01", "1970-12-31"), "period_from"))) {
            assertEquals(Map.of(), totals(in1970(first, other)));
        }
    }

    /** For example a part and the total. */
    @Test
    void oneAmountTwiceOnOnePaperIsOpen() {
        DocumentFact paper =
                new TestPaper("1", "salary_certificate", TestYear.PRIMARY)
                        .francs("net_salary", "0.01")
                        .francs("net_salary", "0.01")
                        .build();

        assertEquals(Map.of(), totals(overview(paper)));
        assertEquals(1, overview(paper).uncheckedValues());
    }

    /** An amount that is in no sum makes no sum too high. */
    @Test
    void anOpenPaperAndOneWith0TakeNothingAway() {
        DocumentFact salary =
                paper("1", "salary_certificate", "net_salary", BANK, TestYear.PRIMARY);
        DocumentFact same = paper("2", "salary_certificate", "net_salary", BANK, TestYear.PRIMARY);
        DocumentFact zero =
                new TestPaper("2", "salary_certificate", TestYear.PRIMARY)
                        .issuer(BANK)
                        .francs("net_salary", "0.00")
                        .build();

        Overview open = overview(salary, OverviewPapers.unchecked(same));
        assertEquals(Map.of("income_work", new BigDecimal("0.01")), totals(open));
        assertEquals(1, open.uncheckedValues());
        assertEquals(Map.of("income_work", new BigDecimal("0.01")), totals(overview(salary, zero)));
        assertEquals(0, overview(salary, zero).uncheckedValues());
    }

    /** A period of a test is in 1970. */
    private static Overview in1970(DocumentFact... papers) {
        return OverviewRules.of(
                new YearFacts(1970, TestYear.couple().facts().persons(), List.of(papers)));
    }

    private static DocumentFact taxStatement(String issuer) {
        return new TestPaper("1", "bank_tax_statement", TestYear.PRIMARY)
                .issuer(issuer)
                .francs("income_a", "0.01")
                .francs("income_b", "0.01")
                .francs("tax_value_total", "0.01")
                .francs("withholding_claim", "0.01")
                .build();
    }

    private static DocumentFact account(String name, String issuer, String number) {
        return new TestPaper(name, "bank_interest_statement", TestYear.PRIMARY)
                .issuer(issuer)
                .francs("interest_gross", "0.01")
                .francs("tax_value", "0.01")
                .francs("withholding_tax", "0.01")
                .word("account_last4", ValueType.IDENTIFIER, number)
                .build();
    }

    private static DocumentFact premium(String name, UUID person, String number) {
        return new TestPaper(name, "health_premiums", person)
                .issuer("TEST insurer")
                .francs("premiums_health", "0.01")
                .word("invoice_number", ValueType.IDENTIFIER, number)
                .build();
    }

    private static DocumentFact bill(String name, String number) {
        return new TestPaper(name, "insurance_premium", TestYear.PRIMARY)
                .issuer("TEST insurer")
                .francs("amount", "0.01")
                .word("invoice_number", ValueType.IDENTIFIER, number)
                .build();
    }

    private static DocumentFact paper(
            String name, String type, String field, String issuer, UUID person) {
        return new TestPaper(name, type, person).issuer(issuer).francs(field, "0.01").build();
    }

    private static DocumentFact job(String name, String from, String to) {
        return new TestPaper(name, "salary_certificate", TestYear.PRIMARY)
                .issuer("TEST employer")
                .francs("net_salary", "0.01")
                .word("period_from", ValueType.DATE, from)
                .word("period_to", ValueType.DATE, to)
                .build();
    }
}
