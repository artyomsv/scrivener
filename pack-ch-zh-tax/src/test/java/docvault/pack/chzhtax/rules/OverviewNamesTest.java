package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.section;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static docvault.pack.chzhtax.rules.TestYear.CHILD;
import static docvault.pack.chzhtax.rules.TestYear.PARTNER;
import static docvault.pack.chzhtax.rules.TestYear.PRIMARY;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-02: two amounts of one field on one paper count only if each has its own name. An amount
 * without a name can be the total of all persons (docs/spec/07, section 9.1).
 */
@Covers("FR-87")
class OverviewNamesTest {

    private static final UUID SECOND = TestYear.id("TEST-child-2");
    private static final UUID SUPPORTED = TestYear.id("TEST-other");

    private static final int YOUNG = 2015;

    /**
     * A part and its total, on a paper of each of the two persons. The rest is what the paper needs
     * too, for each person.
     */
    @ParameterizedTest
    @CsvSource({
        "salary_certificate, net_salary, '', income_work, 0.03",
        "salary_certificate, gross_salary, net_salary=0.02, income_work, 0.04",
        "daily_allowance, amount, '', income_allowances, 0.03",
        "pillar3a_certificate, paid_ordinary, '', deduction_provision, 0.03",
        "pillar3a_certificate, paid_purchase, '', deduction_provision, 0.03",
        "pension_fund_purchase, amount, '', deduction_provision, 0.03",
        "health_costs_overview, own_share_total, '', deduction_health, 0.03",
        "health_costs_overview, not_covered, own_share_total=0.00, deduction_health, 0.03",
        "medical_bill, amount_total, amount_reimbursed=0.00, deduction_health, 0.03",
        "medical_bill, amount_reimbursed, amount_total=0.02, deduction_health, 0.01",
        "education_cost, amount, paid_by_others=0.00, deduction_other, 0.03",
        "education_cost, paid_by_others, amount=0.02, deduction_other, 0.01",
        "health_premiums, premiums_health, premium_reduction=0.00, insurance, 0.03",
        "health_premiums, premiums_accident, premium_reduction=0.00, insurance, 0.03",
        "health_premiums, premium_reduction, premiums_health=0.02, insurance, 0.01"
    })
    void onlyTwoNamesMakeTwoAmounts(
            String type, String field, String rest, String section, String sum) {
        for (UUID holder : List.of(PRIMARY, PARTNER)) {
            UUID other = holder.equals(PRIMARY) ? PARTNER : PRIMARY;
            for (String own : List.of("0.01", "0.02")) {
                String others = own.equals("0.01") ? "0.02" : "0.01";
                TestPaper named =
                        paper(type, holder, rest)
                                .francs(field, own, holder)
                                .francs(field, others, other);
                assertTotal(section, sum, overview(named.build()));

                TestPaper first =
                        paper(type, holder, rest).francs(field, own).francs(field, others, other);
                TestPaper last =
                        paper(type, holder, rest).francs(field, others, other).francs(field, own);
                for (TestPaper unnamed : List.of(first, last)) {
                    Overview found = overview(unnamed.build());
                    assertOpen(1, found);
                    // No amount goes away in silence.
                    assertEquals(shown(overview(named.build()), section), shown(found, section));
                }
            }
        }
    }

    /** The usual bill for a family. Each person needs a name, also the one of the paper. */
    @Test
    void oneAmountWithoutANameIsEnoughToMakeTheBillOfAFamilyOpen() {
        TestPaper named =
                new TestPaper("1", "health_premiums", PRIMARY)
                        .francs("premiums_health", "0.01", PRIMARY)
                        .francs("premiums_health", "0.01", PARTNER)
                        .francs("premiums_health", "0.01", CHILD);
        assertTotal("insurance", "0.03", family(named));

        TestPaper unnamed =
                new TestPaper("1", "health_premiums", PRIMARY)
                        .francs("premiums_health", "0.01")
                        .francs("premiums_health", "0.01", PARTNER)
                        .francs("premiums_health", "0.01", CHILD);
        assertOpen(1, family(unnamed));
    }

    /** Else the strict rule would leave out each usual paper. */
    @Test
    void oneAmountWithoutANameIsOfThePersonOfThePaper() {
        TestPaper paper = new TestPaper("1", "salary_certificate", PRIMARY);
        assertTotal("income_work", "0.01", overview(paper.francs("net_salary", "0.01").build()));
    }

    /** Nobody is no name too, so only the two names at the amounts are a proof. */
    @Test
    void aPaperThatNamesNobodyNeedsTwoNamesToo() {
        TestPaper named = paper("daily_allowance", null, "").francs("amount", "0.01", PRIMARY);
        assertTotal(
                "income_allowances",
                "0.03",
                overview(named.francs("amount", "0.02", PARTNER).build()));

        for (UUID person : List.of(PRIMARY, PARTNER)) {
            TestPaper first = paper("daily_allowance", null, "").francs("amount", "0.01");
            assertOpen(1, overview(first.francs("amount", "0.02", person).build()));
            TestPaper last = paper("daily_allowance", null, "").francs("amount", "0.01", person);
            assertOpen(1, overview(last.francs("amount", "0.02").build()));
        }
        TestPaper none = paper("daily_allowance", null, "").francs("amount", "0.01");
        assertOpen(1, overview(none.francs("amount", "0.02").build()));
    }

    /** The unnamed amount can be the total of the two parts. */
    @Test
    void oneNameTwiceBesideATotalWithoutANameIsOpen() {
        for (UUID holder : List.of(PRIMARY, PARTNER)) {
            for (UUID named : List.of(PRIMARY, PARTNER)) {
                for (int total = 0; total < 3; total++) {
                    TestPaper paper = paper("salary_certificate", holder, "");
                    for (int place = 0; place < 3; place++) {
                        boolean isTotal = place == total;
                        paper.francs(
                                "net_salary", isTotal ? "0.02" : "0.01", isTotal ? null : named);
                    }
                    assertOpen(1, overview(paper.build()));
                }
            }
        }
    }

    /** A wrong reading must not count, and it is no proof that the other amount is right. */
    @Test
    void anUncheckedAmountBesideANamedOneIsOpen() {
        for (UUID holder : List.of(PRIMARY, PARTNER)) {
            UUID other = holder.equals(PRIMARY) ? PARTNER : PRIMARY;
            for (UUID unchecked : Arrays.asList(null, holder)) {
                TestPaper paper =
                        paper("pillar3a_certificate", holder, "")
                                .francs("paid_ordinary", "0.01", other)
                                .unchecked()
                                .francs("paid_ordinary", "0.02", unchecked);
                assertOpen(1, overview(paper.build()));
            }
        }
    }

    /** The certificate of one child can show the total of both. */
    @Test
    void aNurseryWithATotalWithoutANameIsOpen() {
        assertTotal(
                "deduction_children",
                "0.03",
                family(
                        nursery(CHILD)
                                .francs("costs_total", "0.01", CHILD)
                                .francs("costs_total", "0.02", SECOND)));
        for (UUID holder : List.of(CHILD, SECOND, PRIMARY, PARTNER)) {
            UUID named = holder.equals(SECOND) ? CHILD : SECOND;
            assertOpen(
                    1,
                    family(
                            nursery(holder)
                                    .francs("costs_total", "0.01", named)
                                    .francs("costs_total", "0.02")));
            assertOpen(
                    1,
                    family(
                            nursery(holder)
                                    .francs("costs_total", "0.01")
                                    .francs("costs_total", "0.02", named)));
        }
    }

    /** Only two children make two allowances, as in the guide. */
    @Test
    void anAllowanceBesideOneThatNamesNoChildIsOpen() {
        for (UUID holder : List.of(PRIMARY, PARTNER)) {
            TestPaper two = allowance(holder).francs("amount", "0.01", CHILD);
            assertTotal("income_allowances", "0.03", family(two.francs("amount", "0.02", SECOND)));

            TestPaper unnamed = allowance(holder).francs("amount", "0.01", CHILD);
            assertOpen(1, family(unnamed.francs("amount", "0.02")));
            for (UUID other : List.of(PRIMARY, PARTNER, SUPPORTED)) {
                TestPaper named = allowance(holder).francs("amount", "0.01", CHILD);
                assertOpen(1, family(named.francs("amount", "0.02", other)));
            }
        }
    }

    /** On a list, the rows and their checked numbers are the proof, and not the names. */
    @Test
    void theRowsOfAListNeedNoNames() {
        TestPaper rows = new TestPaper("1", "bank_interest_statement", PRIMARY);
        account(rows.row(1), "TEST-1", "0.01", null);
        account(rows.row(2), "TEST-2", "0.02", PARTNER);
        Overview counted = overview(rows.build());
        assertEquals(new BigDecimal("0.03"), totals(counted).get("assets"));
        assertEquals(0, counted.uncheckedValues());

        TestPaper total =
                new TestPaper("1", "bank_interest_statement", PRIMARY)
                        .francs("tax_value", "0.03")
                        .francs("interest_gross", "0.00");
        account(total.row(1), "TEST-1", "0.01", PRIMARY);
        account(total.row(2), "TEST-2", "0.02", PARTNER);
        // Income and assets
        assertOpen(2, overview(total.build()));

        TestPaper names = new TestPaper("1", "bank_interest_statement", PRIMARY);
        account(names, "TEST-1", "0.01", PRIMARY);
        account(names, "TEST-2", "0.02", PARTNER);
        assertOpen(2, overview(names.build()));
    }

    private static void account(TestPaper paper, String number, String balance, UUID person) {
        paper.word("account_last4", ValueType.IDENTIFIER, number)
                .francs("tax_value", balance, person)
                .francs("interest_gross", "0.00", person);
    }

    private static TestPaper paper(String type, UUID holder, String rest) {
        TestPaper paper = new TestPaper("1", type, holder);
        switch (type) {
            case "daily_allowance" -> paper.word("paid_directly", ValueType.YES_NO, "true");
            case "medical_bill" -> paper.word("in_insurer_overview", ValueType.YES_NO, "false");
            case "health_premiums" -> paper.word("reduction_included", ValueType.YES_NO, "false");
            default -> {}
        }
        if (!rest.isEmpty()) {
            String[] sides = rest.split("=", -1);
            paper.francs(sides[0], sides[1], PRIMARY).francs(sides[0], sides[1], PARTNER);
        }
        return paper;
    }

    private static TestPaper nursery(UUID holder) {
        return new TestPaper("1", "childcare_statement", holder);
    }

    private static TestPaper allowance(UUID holder) {
        return new TestPaper("1", "family_allowance", holder)
                .word("paid_directly", ValueType.YES_NO, "true");
    }

    private static Overview family(TestPaper paper) {
        return OverviewRules.of(
                TestYear.couple()
                        .person(CHILD, "CHILD", YOUNG)
                        .person(SECOND, "CHILD", YOUNG)
                        .person(SUPPORTED, "OTHER")
                        .document(paper.build())
                        .facts());
    }

    private static Set<UUID> shown(Overview found, String section) {
        return Set.copyOf(section(found, section).valueIds());
    }

    private static void assertTotal(String section, String sum, Overview found) {
        assertEquals(Map.of(section, new BigDecimal(sum)), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    private static void assertOpen(int uncheckedValues, Overview found) {
        assertEquals(Map.of(), totals(found));
        assertEquals(uncheckedValues, found.uncheckedValues());
    }
}
