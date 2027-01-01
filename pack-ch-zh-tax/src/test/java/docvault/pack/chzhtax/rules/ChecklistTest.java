package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChecklistPapers.bornIn;
import static docvault.pack.chzhtax.rules.ChecklistPapers.eachRow;
import static docvault.pack.chzhtax.rules.ChecklistPapers.items;
import static docvault.pack.chzhtax.rules.ChecklistPapers.keyField;
import static docvault.pack.chzhtax.rules.ChecklistPapers.ofNobody;
import static docvault.pack.chzhtax.rules.ChecklistPapers.paper;
import static docvault.pack.chzhtax.rules.ChecklistPapers.salary;
import static docvault.pack.chzhtax.rules.ChecklistPapers.shown;
import static docvault.pack.chzhtax.rules.ChecklistPapers.state;
import static docvault.pack.chzhtax.rules.ChecklistPapers.withChild;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.ItemState;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-02: the checklist of a year without a year before (docs/spec/07, section 8). */
@Covers("FR-30")
class ChecklistTest {

    @Test
    void anEmptyYearMissesThePapersThatEachYearHas() {
        assertEquals(
                List.of("salary MISSING 0", "bank MISSING 0", "premiums MISSING 0"),
                shown(TestYear.single().facts()));
    }

    @Test
    void aYearWithoutPersonsMissesOnlyTheBank() {
        assertEquals(List.of("bank MISSING 0"), shown(new TestYear().facts()));
    }

    @Test
    void onePaperChangesOnlyItsItem() {
        YearFacts facts = TestYear.single().document(salary("job").build()).facts();

        assertEquals(
                List.of("salary PRESENT 1", "bank MISSING 0", "premiums MISSING 0"), shown(facts));
        assertEquals(List.of(TestYear.id("TEST-job")), items(facts).getFirst().documentIds());
    }

    @Test
    void allPapersAreHereInTheOrderOfTheTable() {
        YearFacts facts = eachRow().facts();

        assertEquals(
                ChecklistPapers.rowsWithPapers().stream()
                        .map(row -> row.id() + " PRESENT 1")
                        .toList(),
                shown(facts).stream()
                        .map(item -> item.replace("PRESENT 2", "PRESENT 1"))
                        .distinct()
                        .toList());
        assertTrue(shown(facts).contains("bank PRESENT 2"));
        assertTrue(shown(facts).contains("health_costs PRESENT 2"));
    }

    @Test
    void aPaperWithoutARowIsNotInTheList() {
        TestYear year = TestYear.single();
        for (String type :
                List.of("daily_allowance", "insurance_premium", "tax_bill", "filed_return")) {
            year.paper(type, TestYear.PRIMARY, Map.of());
        }

        assertEquals(shown(TestYear.single().facts()), shown(year.facts()));
    }

    @ParameterizedTest
    @CsvSource({
        "salary, salary_certificate, period_from",
        "salary, salary_certificate, period_to",
        "transport, transport_pass, valid_from",
        "transport, transport_pass, valid_to",
        "health_costs, medical_bill, invoice_date",
        "donations, donation_receipt, date"
    })
    void aPaperOfAnotherYearIsNotSimplyHere(String row, String type, String field) {
        assertEquals("TO_CHECK", stateOfDated(row, type, field, "2025-12-31"));
        assertEquals("TO_CHECK", stateOfDated(row, type, field, "2027-01-01"));
        assertEquals("PRESENT", stateOfDated(row, type, field, "2026-01-01"));
        assertEquals("PRESENT", stateOfDated(row, type, field, "2026-12-31"));
    }

    private static String stateOfDated(String row, String type, String field, String date) {
        TestPaper paper =
                new TestPaper("dated", type, TestYear.PRIMARY)
                        .francs(keyField(type), "0.01")
                        .word(field, ValueType.DATE, date);
        return state(TestYear.single().document(paper.build()).facts(), row);
    }

    @Test
    void eachAdultNeedsAnOwnCertificate() {
        TestYear couple = TestYear.couple();
        assertEquals(
                List.of(
                        "salary MISSING 0",
                        "salary MISSING 0",
                        "bank MISSING 0",
                        "premiums MISSING 0",
                        "premiums MISSING 0"),
                shown(couple.facts()));

        couple.document(
                new TestPaper("job", "salary_certificate", TestYear.PARTNER)
                        .francs("net_salary", "0.01")
                        .build());

        assertEquals(
                List.of("salary MISSING 0", "salary PRESENT 1"),
                shown(couple.facts()).subList(0, 2));
    }

    @Test
    void aPaperThatNamesNobodyCanBeOfEachAdult() {
        DocumentFact paper = ofNobody(salary("job").build());

        assertEquals(
                List.of("salary TO_CHECK 1", "salary TO_CHECK 1"),
                shown(TestYear.couple().document(paper).facts()).subList(0, 2));
    }

    /** No other person is expected, so the user finds it at the first one. */
    @Test
    void anUnexpectedPaperThatNamesNobodyIsNotLost() {
        DocumentFact paper = ofNobody(paper("pass", "transport_pass").build());

        assertEquals("TO_CHECK", state(TestYear.couple().document(paper).facts(), "transport"));
    }

    @Test
    void aChildNeedsPremiumsAndNoCertificateOfSalary() {
        assertEquals(
                List.of(
                        "salary MISSING 0",
                        "bank MISSING 0",
                        "premiums MISSING 0",
                        "premiums MISSING 0"),
                shown(withChild(2026).facts()));
    }

    @Test
    void aChildThatIsNotYetBornNeedsNothing() {
        assertEquals(shown(TestYear.single().facts()), shown(bornIn(2027)));
        assertEquals(shown(withChild(2026).facts()), shown(bornIn(2026)));
    }

    @Test
    void aSupportedPersonNeedsNothing() {
        assertEquals(
                shown(TestYear.single().facts()),
                shown(TestYear.single().person(TestYear.id("TEST-other"), "OTHER").facts()));
    }

    @Test
    void oneCertificateCanShowThePremiumsOfAFamily() {
        TestPaper family =
                paper("family", "health_premiums")
                        .francs("premiums_health", "0.01", TestYear.CHILD);

        assertEquals(
                List.of("premiums PRESENT 1", "premiums PRESENT 1"),
                shown(withChild(2020).document(family.build()).facts()).subList(2, 4));
    }

    @Test
    void aChildcarePaperIsOfAChild() {
        DocumentFact ofChild =
                paper("care", "childcare_statement")
                        .francs("costs_total", "0.01", TestYear.CHILD)
                        .build();
        assertEquals("PRESENT", state(withChild(2020).document(ofChild).facts(), "childcare"));

        DocumentFact ofParent = paper("care", "childcare_statement").build();
        assertEquals("TO_CHECK", state(withChild(2020).document(ofParent).facts(), "childcare"));
    }

    @Test
    void oneUncheckedKeyValueMustBeChecked() {
        TestYear year =
                TestYear.single()
                        .document(salary("one").build())
                        .document(
                                salary("two").word("side_job", ValueType.YES_NO, "false").build());

        assertEquals("PRESENT", state(year.facts(), "salary"));
        assertEquals("TO_CHECK", state(year.unchecked(TestYear.id("TEST-two-0")), "salary"));
        // No key value
        assertEquals("PRESENT", state(year.unchecked(TestYear.id("TEST-two-1")), "salary"));
    }

    @Test
    void aBillHasNoKeyValueSoEachOneCounts() {
        TestYear year = TestYear.single().document(paper("bill", "medical_bill").build());

        assertEquals("PRESENT", state(year.facts(), "health_costs"));
        assertEquals("TO_CHECK", state(year.unchecked(TestYear.id("TEST-bill-0")), "health_costs"));
    }

    @Test
    void aPaperWithoutItsKeyValueMustBeChecked() {
        TestPaper empty = new TestPaper("job", "salary_certificate", TestYear.PRIMARY);
        assertEquals(
                "TO_CHECK", state(TestYear.single().document(empty.build()).facts(), "salary"));

        empty.word("side_job", ValueType.YES_NO, "false");
        assertEquals(
                "TO_CHECK", state(TestYear.single().document(empty.build()).facts(), "salary"));
    }

    @Test
    void onlyTheUserSaysThatAPaperIsNotNeeded() {
        Set<ItemState> states =
                Stream.of(TestYear.single().facts(), eachRow().facts(), TestYear.complete().facts())
                        .flatMap(facts -> items(facts).stream())
                        .map(ChecklistItem::state)
                        .collect(Collectors.toSet());

        assertEquals(Set.of(ItemState.PRESENT, ItemState.TO_CHECK, ItemState.MISSING), states);
    }
}
