package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.TestYear.CHILD;
import static docvault.pack.chzhtax.rules.TestYear.PARTNER;
import static docvault.pack.chzhtax.rules.TestYear.PRIMARY;
import static docvault.pack.chzhtax.rules.TwoYears.CENT;
import static docvault.pack.chzhtax.rules.TwoYears.HIGH;
import static docvault.pack.chzhtax.rules.TwoYears.changes;
import static docvault.pack.chzhtax.rules.TwoYears.findings;
import static docvault.pack.chzhtax.rules.TwoYears.ofKind;
import static docvault.pack.chzhtax.rules.TwoYears.year;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Finding;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-AGT-07: what two years of one household ask (docs/spec/07, section 9.3). */
@Covers("FR-66")
class TwoYearsTest {

    private static final int CHILD_BORN = 2016;

    private static final List<String> SALARY = List.of("change_income_work");

    /** One of two certificates is not here yet. It is asked for, and the lower sum too. */
    @Test
    void aYearWithAPartOfItsPapersAsksForTheOthers() {
        DocumentFact gone = salary("one", PRIMARY, HIGH);
        List<Finding> found =
                findings(
                        year(2026, salary("two", PRIMARY, HIGH)),
                        year(2025, gone, salary("two", PRIMARY, HIGH)));

        assertEquals(SALARY, ofKind("LARGE_CHANGE", found));
        assertEquals(
                List.of(gone.documentId()),
                found.stream()
                        .filter(finding -> finding.textKey().endsWith("missing_salary_again"))
                        .flatMap(finding -> finding.documentIds().stream())
                        .toList());
    }

    @Test
    void aSectionOfOneYearNamesOnlyTheValuesOfThisYear() {
        DocumentFact both = salary("both", PRIMARY, CENT);
        DocumentFact donation = donation(HIGH);
        for (boolean isNew : List.of(true, false)) {
            YearFacts with = year(isNew ? 2026 : 2025, both, donation);
            YearFacts without = year(isNew ? 2025 : 2026, both);
            List<Finding> all = isNew ? findings(with, without) : findings(without, with);
            List<Finding> found =
                    all.stream().filter(finding -> finding.kind().equals("LARGE_CHANGE")).toList();

            assertEquals(1, found.size());
            assertEquals(List.of(donation.documentId()), found.getFirst().documentIds());
            assertEquals(
                    donation.values().stream().map(ValueFact::valueId).toList(),
                    found.getFirst().valueIds());
        }
    }

    /** Each year is judged by its own household. */
    @Test
    void aPersonWhoIsNewOrGoneChangesTheSum() {
        DocumentFact first = salary("one", PRIMARY, CENT);
        DocumentFact second = salary("two", PARTNER, HIGH);

        assertEquals(
                SALARY,
                changes(
                        year(2026, TestYear.couple(), first, second),
                        year(2025, TestYear.single(), first)));

        List<Finding> gone =
                findings(
                        year(2026, TestYear.single(), first),
                        year(2025, TestYear.couple(), first, second));
        assertEquals(SALARY, ofKind("LARGE_CHANGE", gone));
        assertFalse(ofKind("MISSING_PAPER", gone).contains("missing_salary_again"));
    }

    /** A paper of somebody who was not in the household of its year is open. */
    @Test
    void aPaperOfAnUnknownPersonStopsTheComparison() {
        DocumentFact first = salary("one", PRIMARY, CENT);
        DocumentFact second = salary("two", PARTNER, HIGH);

        assertEquals(
                List.of(),
                changes(
                        year(2026, TestYear.couple(), first, second),
                        year(2025, TestYear.single(), first, second)));
    }

    /** An amount below 0 is never in a sum, so no sum changes its sign. */
    @Test
    void anAmountBelow0IsNotCompared() {
        DocumentFact below = salary("below", PRIMARY, "-" + HIGH);
        for (String amount : List.of("0.00", CENT, HIGH)) {
            DocumentFact above = salary("above", PRIMARY, amount);
            assertEquals(
                    List.of(),
                    changes(year(2026, below, donation(CENT)), year(2025, above, donation(CENT))));
            assertEquals(
                    List.of(),
                    changes(year(2026, above, donation(CENT)), year(2025, below, donation(CENT))));
        }
    }

    @Test
    void aSumOf0IsNeitherNewNorGone() {
        DocumentFact zero = salary("zero", PRIMARY, "0.00");

        assertEquals(
                List.of(), changes(year(2026, zero, donation(CENT)), year(2025, donation(CENT))));
        assertEquals(
                List.of(), changes(year(2026, donation(CENT)), year(2025, zero, donation(CENT))));
        assertEquals(List.of(), changes(year(2026, zero), year(2025, zero)));
    }

    /** The example of section 9.3: each sum changed above both limits, and not each one asks. */
    @Test
    void aUsualHouseholdGetsAQuestionOnlyForItsSureSections() {
        List<String> sure =
                List.of(
                        "change_income_work",
                        "change_deduction_provision",
                        "change_deduction_children",
                        "change_deduction_health",
                        "change_deduction_other",
                        "change_insurance");
        List<String> ofTwoAccountsAndTwoDebts =
                List.of(
                        "change_income_assets",
                        "change_debt_interest",
                        "change_assets",
                        "change_debts",
                        "change_withholding_claim");

        assertEquals(sure, changes(household(2026, HIGH, 2), household(2025, CENT, 2)));
        assertEquals(
                Stream.concat(sure.stream(), ofTwoAccountsAndTwoDebts.stream()).sorted().toList(),
                changes(household(2026, HIGH, 1), household(2025, CENT, 1)).stream()
                        .sorted()
                        .toList());
    }

    /** As after the upload. The missing papers are asked for also then. */
    @Test
    void aHouseholdThatCheckedNothingGetsNoQuestionAboutASum() {
        YearFacts now = household(2026, HIGH, 1);
        YearFacts unchecked =
                new YearFacts(
                        2026,
                        now.persons(),
                        now.documents().stream().map(OverviewPapers::unchecked).toList());
        List<Finding> found = findings(unchecked, household(2025, CENT, 1));

        assertEquals(List.of(), ofKind("LARGE_CHANGE", found));
        assertTrue(ofKind("MISSING_PAPER", found).contains("missing_last_return"));
    }

    /**
     * A couple with a child and one paper of each usual kind.
     *
     * @param things the number of accounts on the paper of the bank, and of debts on its other one
     */
    private static YearFacts household(int year, String amount, int things) {
        TestPaper accounts = paper("bank_interest_statement", PRIMARY).issuer("TEST aaa");
        TestPaper debts = paper("debt_statement", PRIMARY).issuer("TEST bbb");
        for (int thing = 0; thing < things; thing++) {
            accounts.word("account_last4", ValueType.IDENTIFIER, "TEST-" + thing)
                    .francs("interest_gross", amount)
                    .francs("withholding_tax", amount)
                    .francs("tax_value", amount);
            debts.francs("debt", amount).francs("interest", amount);
        }
        return year(
                year,
                TestYear.couple().person(CHILD, "CHILD", CHILD_BORN),
                salary("one", PRIMARY, amount),
                salary("two", PARTNER, amount),
                paper("family_allowance", PRIMARY)
                        .francs("amount", amount, CHILD)
                        .word("paid_directly", ValueType.YES_NO, "false")
                        .build(),
                accounts.build(),
                debts.build(),
                paper("health_premiums", PRIMARY)
                        .francs("premiums_health", amount, PRIMARY)
                        .francs("premiums_health", amount, PARTNER)
                        .francs("premiums_health", amount, CHILD)
                        .build(),
                paper("pillar3a_certificate", PRIMARY).francs("paid_ordinary", amount).build(),
                paper("childcare_statement", CHILD).francs("costs_total", amount).build(),
                paper("health_costs_overview", PRIMARY).francs("own_share_total", amount).build(),
                donation(amount));
    }

    private static TestPaper paper(String type, UUID person) {
        return new TestPaper(type, type, person);
    }

    private static DocumentFact salary(String name, UUID person, String amount) {
        return new TestPaper(name, "salary_certificate", person)
                .francs("net_salary", amount)
                .build();
    }

    private static DocumentFact donation(String amount) {
        return paper("donation_receipt", PRIMARY).francs("amount", amount).build();
    }
}
