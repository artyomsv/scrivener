package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.section;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.TestValues.francs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.Overview;
import docvault.pack.api.OverviewSection;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.SpecTable;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-PAC-02: the sums of a year hold only checked values (docs/spec/07, section 9.1). */
@Covers("FR-87")
class OverviewTest {

    /** So no net sum and no tax can come in: the table of the specification has none. */
    @Test
    void theSectionsAreThoseOfTheSpecification() throws IOException {
        List<String> written =
                SpecTable.rows(SpecTable.read(), "### 9.1 ", "### 9.2 ", 2).stream()
                        .map(row -> OverviewRules.PREFIX + SpecTable.code(row.getFirst()))
                        .toList();

        assertEquals(12, written.size());
        assertEquals(written, overview().sections().stream().map(OverviewSection::id).toList());
    }

    @Test
    void aYearWithoutPapersHasNoTotalAndNever0() {
        Overview empty = overview();

        assertEquals(Map.of(), totals(empty));
        assertEquals(0, empty.uncheckedValues());
        assertTrue(empty.sections().stream().allMatch(found -> found.valueIds().isEmpty()));
    }

    /** Each amount of each section, with a paper that has all other fields. */
    @Test
    void anUncheckedCentChangesOnlyTheNumberOfUncheckedValues() {
        for (OverviewRow row : OverviewRow.ALL) {
            for (Part part : row.parts()) {
                DocumentFact checked = OverviewPapers.complete("checked", part);
                DocumentFact machine =
                        OverviewPapers.unchecked(OverviewPapers.complete("machine", part));
                Overview before = overview(checked);
                Overview after = overview(checked, machine);

                assertTrue(totals(before).containsKey(row.id()), row.id());
                assertEquals(0, before.uncheckedValues(), row.id());
                assertEquals(totals(before), totals(after), row.id());
                assertTrue(after.uncheckedValues() > 0, row.id());
                assertEquals(Map.of(), totals(overview(machine)), row.id());
            }
        }
    }

    @Test
    void anUncheckedValueIsShownAndCountedOnce() {
        DocumentFact checked = salary("1").build();
        DocumentFact machine = OverviewPapers.unchecked(salary("2").build());
        Overview found = overview(checked, machine);

        assertEquals(francs("0.01"), section(found, "income_work").total());
        assertEquals(1, found.uncheckedValues());
        assertEquals(
                Set.of(idOf(checked), idOf(machine)),
                Set.copyOf(section(found, "income_work").valueIds()));
    }

    /** A checked 0.00 is an amount, other than no paper. */
    @Test
    void aCheckedZeroHasATotal() {
        DocumentFact paper =
                new TestPaper("1", "debt_statement", TestYear.PRIMARY)
                        .francs("debt", "0.00")
                        .francs("interest", "0.00")
                        .build();

        BigDecimal zero = new BigDecimal("0.00");
        assertEquals(Map.of("debts", zero, "debt_interest", zero), totals(overview(paper)));
    }

    @Test
    void aValueOutsideTheSectionsIsNotCounted() {
        DocumentFact paper =
                OverviewPapers.unchecked(
                        salary("1").francs("gross_salary", "0.01").build(), "gross_salary");

        assertEquals(0, overview(paper).uncheckedValues());
        assertEquals(1, section(overview(paper), "income_work").valueIds().size());
    }

    @Test
    void anAmountThatIsNoUsableAmountIsOpen() {
        Money euro = new Money(new BigDecimal("0.01"), "EUR");
        for (TestPaper paper :
                List.of(
                        empty().money("net_salary", euro),
                        empty().unreadable("net_salary"),
                        empty().francs("net_salary", "-0.01"))) {
            Overview found = overview(paper.build(), salary("2").build());
            assertEquals(Map.of("income_work", new BigDecimal("0.01")), totals(found));
            assertEquals(1, found.uncheckedValues());
        }
    }

    /** A second amount of the same field is the check of the first one. */
    @Test
    void aCalculatedSalaryIsNoSecondSalary() {
        DocumentFact both = OverviewPapers.withCalculated(salary("1").build(), "net_salary");
        DocumentFact alone = OverviewPapers.withCalculated(empty().build(), "net_salary");

        assertEquals(overview(salary("1").build()), overview(both));
        assertEquals(Map.of(), totals(overview(alone)));
        assertEquals(1, overview(alone).uncheckedValues());
    }

    @Test
    void theOrderOfThePapersChangesNothing() {
        List<DocumentFact> papers = new ArrayList<>();
        for (OverviewRow row : OverviewRow.ALL) {
            for (Part part : row.parts()) {
                // "aaa", "bbb" and so on: 23 issuers that nobody takes for one.
                String issuer = String.valueOf((char) ('a' + papers.size())).repeat(3);
                papers.add(OverviewPapers.complete(issuer, part));
            }
        }
        Overview first = overview(papers.toArray(DocumentFact[]::new));
        Collections.reverse(papers);

        assertEquals(first, overview(papers.toArray(DocumentFact[]::new)));
        assertEquals(OverviewRow.ALL.size(), totals(first).size());
        assertEquals(0, first.uncheckedValues());
    }

    @Test
    void anArchiveYearHasSumsToo() {
        YearFacts old =
                new YearFacts(
                        2000, TestYear.couple().facts().persons(), List.of(salary("1").build()));

        assertEquals(Map.of("income_work", new BigDecimal("0.01")), totals(OverviewRules.of(old)));
    }

    /** Only a person's "yes" says that the money did not come with the salary. */
    @Test
    void anAllowanceCountsOnlyIfItWasPaidDirectly() {
        for (String type : List.of("family_allowance", "daily_allowance")) {
            DocumentFact yes = allowance(type, "true");
            assertEquals(1, totals(overview(yes)).size(), type);

            Overview no = overview(allowance(type, "false"));
            assertEquals(Map.of(), totals(no), type);
            assertEquals(0, no.uncheckedValues(), type);
            assertEquals(List.of(), section(no, "income_allowances").valueIds(), type);

            Overview open = overview(OverviewPapers.unchecked(yes, "paid_directly"));
            assertEquals(Map.of(), totals(open), type);
            assertEquals(1, open.uncheckedValues(), type);
            assertEquals(2, section(open, "income_allowances").valueIds().size(), type);

            Overview silent =
                    overview(
                            new TestPaper("1", type, TestYear.PRIMARY)
                                    .francs("amount", "0.01")
                                    .build());
            assertEquals(Map.of(), totals(silent), type);
            assertEquals(1, silent.uncheckedValues(), type);
        }
    }

    /** The usual papers of two persons, each one checked. None of them is left out. */
    @Test
    void thePapersOfAUsualHouseholdCount() {
        TestPaper bill =
                new TestPaper("bill", "medical_bill", TestYear.PARTNER)
                        .francs("amount_total", "0.01")
                        .word("in_insurer_overview", ValueType.YES_NO, "false");
        List<DocumentFact> papers =
                new ArrayList<>(
                        List.of(
                                salary("1").build(),
                                new TestPaper("2", "salary_certificate", TestYear.PARTNER)
                                        .francs("net_salary", "0.02")
                                        .build(),
                                new TestPaper("3", "bank_tax_statement", TestYear.PRIMARY)
                                        .issuer("TEST aaa")
                                        .word("client_last4", ValueType.IDENTIFIER, "TEST-1")
                                        .francs("income_a", "0.03")
                                        .francs("income_b", "0.01")
                                        .francs("tax_value_total", "0.05")
                                        .francs("withholding_claim", "0.01")
                                        .build(),
                                new TestPaper("4", "bank_interest_statement", TestYear.PARTNER)
                                        .issuer("TEST bbb")
                                        .word("account_last4", ValueType.IDENTIFIER, "TEST-2")
                                        .francs("interest_gross", "0.01")
                                        .francs("tax_value", "0.02")
                                        .francs("withholding_tax", "0.00")
                                        .build(),
                                new TestPaper("5", "health_premiums", TestYear.PRIMARY)
                                        .francs("premiums_health", "0.04")
                                        .build()));
        // A bill that the person paid alone waits for the answer "0.00 came back".
        papers.add(bill.build());
        assertEquals(1, overview(papers.toArray(DocumentFact[]::new)).uncheckedValues());
        papers.set(papers.size() - 1, bill.francs("amount_reimbursed", "0.00").build());

        Overview found = overview(papers.toArray(DocumentFact[]::new));
        assertEquals(
                Map.of(
                        "income_work", new BigDecimal("0.03"),
                        "income_assets", new BigDecimal("0.05"),
                        "assets", new BigDecimal("0.07"),
                        "withholding_claim", new BigDecimal("0.01"),
                        "insurance", new BigDecimal("0.04"),
                        "deduction_health", new BigDecimal("0.01")),
                totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static DocumentFact allowance(String type, String paidDirectly) {
        return new TestPaper("1", type, TestYear.PRIMARY)
                .francs("amount", "0.01")
                .word("paid_directly", ValueType.YES_NO, paidDirectly)
                .build();
    }

    private static TestPaper salary(String name) {
        return new TestPaper(name, "salary_certificate", TestYear.PRIMARY)
                .francs("net_salary", "0.01");
    }

    private static TestPaper empty() {
        return new TestPaper("1", "salary_certificate", TestYear.PRIMARY);
    }

    private static UUID idOf(DocumentFact paper) {
        return paper.values().getFirst().valueId();
    }
}
