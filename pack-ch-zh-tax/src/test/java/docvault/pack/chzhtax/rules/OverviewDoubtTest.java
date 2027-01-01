package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.family;
import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.section;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.TestYear.CHILD;
import static docvault.pack.chzhtax.rules.TestYear.PARTNER;
import static docvault.pack.chzhtax.rules.TestYear.PRIMARY;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-02: whose amounts and of which year a sum has (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewDoubtTest {

    /** In the tax year 2026, this child is under age. */
    private static final int YOUNG = 2010;

    private static final int ADULT = 2008;

    private static final BigDecimal CENT = new BigDecimal("0.01");

    @Test
    void theSalaryOfAChildIsNotInTheSumOfTheParents() {
        for (int born : List.of(YOUNG, ADULT)) {
            Overview found =
                    family(
                            born,
                            amount("1", "salary_certificate", "net_salary", PRIMARY),
                            amount("2", "salary_certificate", "net_salary", CHILD));

            assertEquals(Map.of("income_work", CENT), totals(found));
            assertEquals(1, found.uncheckedValues());
            assertEquals(2, section(found, "income_work").valueIds().size());
        }
    }

    @Test
    void theSalariesOfBothParentsAreInTheSum() {
        Overview found =
                family(
                        YOUNG,
                        amount("1", "salary_certificate", "net_salary", PRIMARY),
                        amount("2", "salary_certificate", "net_salary", PARTNER));

        assertEquals(Map.of("income_work", new BigDecimal("0.02")), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    /** With a child in the household, nobody knows whose salary it is. */
    @Test
    void aSalaryThatNamesNobodyIsOpenOnlyWithAChild() {
        DocumentFact paper = nobody(amount("1", "salary_certificate", "net_salary", PRIMARY));

        assertEquals(Map.of("income_work", CENT), totals(overview(paper)));
        assertEquals(Map.of(), totals(family(YOUNG, paper)));
        assertEquals(1, family(YOUNG, paper).uncheckedValues());
    }

    /** The return of the parents has the assets of a child under age, and not of an older one. */
    @ParameterizedTest
    @CsvSource({
        "bank_interest_statement, tax_value, assets, interest_gross",
        "debt_statement, debt, debts, interest",
        "childcare_statement, costs_total, deduction_children, meals_part",
        "insurance_premium, amount, insurance, TEST-other",
        "health_costs_overview, own_share_total, deduction_health, not_covered",
    })
    void thePapersOfAChildCountAsLongAsItIsUnderAge(
            String type, String field, String section, String other) {
        DocumentFact paper =
                new TestPaper("1", type, CHILD).francs(field, "0.01").francs(other, "0.00").build();

        assertEquals(CENT, totals(family(YOUNG, paper)).get(section));
        assertEquals(Map.of(), totals(family(ADULT, paper)));
        assertEquals(List.of(), missing(family(ADULT, paper), section));
        assertEquals(CENT, totals(family(YOUNG, nobody(paper))).get(section));
    }

    /** Rule C03: the paper of a parent can name the child at the amount. */
    @Test
    void aFamilyAllowanceIsOfThePersonOfItsPaper() {
        for (UUID person : List.of(PRIMARY, CHILD)) {
            DocumentFact paper =
                    new TestPaper("1", "family_allowance", person)
                            .francs("amount", "0.01", CHILD)
                            .word("paid_directly", ValueType.YES_NO, "true")
                            .build();

            boolean isOfAParent = person.equals(PRIMARY);
            assertEquals(
                    isOfAParent ? Map.of("income_allowances", CENT) : Map.of(),
                    totals(family(YOUNG, paper)));
            assertEquals(isOfAParent ? 0 : 1, family(YOUNG, paper).uncheckedValues());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "salary_certificate, net_salary, period_from",
        "salary_certificate, net_salary, period_to",
        "donation_receipt, amount, date",
    })
    void aPaperWithADateOutsideTheYearIsOpen(String type, String field, String date) {
        DocumentFact paper =
                new TestPaper("1", type, PRIMARY)
                        .francs(field, "0.01")
                        .word(date, ValueType.DATE, "1970-01-01")
                        .build();

        assertEquals(1, totals(in(1970, paper)).size());
        assertEquals(0, in(1970, paper).uncheckedValues());
        for (DocumentFact other : List.of(paper, OverviewPapers.unchecked(paper, date))) {
            assertEquals(Map.of(), totals(in(1971, other)));
            assertEquals(1, in(1971, other).uncheckedValues());
        }
    }

    @Test
    void aBillWithADateOutsideTheYearIsOpen() {
        DocumentFact bill =
                new TestPaper("1", "medical_bill", PRIMARY)
                        .francs("amount_total", "0.01")
                        .francs("amount_reimbursed", "0.00")
                        .word("in_insurer_overview", ValueType.YES_NO, "false")
                        .word("invoice_date", ValueType.DATE, "1970-01-01")
                        .build();

        assertEquals(Map.of("deduction_health", CENT), totals(in(1970, bill)));
        assertEquals(Map.of(), totals(in(1971, bill)));
        assertEquals(1, in(1971, bill).uncheckedValues());
    }

    /** Empty, if the section shows a value although it has no total. */
    private static List<String> missing(Overview found, String section) {
        return section(found, section).valueIds().isEmpty() ? List.of(section) : List.of();
    }

    private static Overview in(int year, DocumentFact paper) {
        return OverviewRules.of(
                new YearFacts(year, TestYear.couple().facts().persons(), List.of(paper)));
    }

    private static DocumentFact nobody(DocumentFact paper) {
        return new DocumentFact(
                paper.documentId(),
                paper.documentTypeId(),
                Optional.empty(),
                paper.issuer(),
                paper.issuerChecked(),
                paper.values());
    }

    private static DocumentFact amount(String name, String type, String field, UUID person) {
        return new TestPaper(name, type, person).francs(field, "0.01").build();
    }
}
