package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChecklistPapers.PREFIX;
import static docvault.pack.chzhtax.rules.ChecklistPapers.eachRow;
import static docvault.pack.chzhtax.rules.ChecklistPapers.items;
import static docvault.pack.chzhtax.rules.ChecklistPapers.ofNobody;
import static docvault.pack.chzhtax.rules.ChecklistPapers.paper;
import static docvault.pack.chzhtax.rules.ChecklistPapers.salary;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.ItemState;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The items that look at the year before (docs/spec/07, section 8.2). */
@Covers({"FR-30", "FR-33"})
class ChecklistLastYearTest {

    private static final String BANK = "bank_tax_statement";

    @Test
    void aBankWithoutAPaperThisYearIsMissing() {
        TestYear year = TestYear.single().document(bank("new", "TEST Bank B"));
        TestYear before =
                TestYear.single()
                        .document(bank("a", "TEST Bank A"))
                        .document(bank("b", "TEST Bank B"));

        ChecklistItem again = only(year, before, "bank_again");

        assertEquals(ItemState.MISSING, again.state());
        assertTrue(again.seenInPreviousYear());
        assertEquals(Optional.of("TEST Bank A"), again.issuer());
        assertEquals(Optional.empty(), again.personId());
        assertEquals(List.of(), again.documentIds());
        assertEquals(ItemState.PRESENT, only(year, before, "bank").state());
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEST Bänk AG", "test bank gmbh", "TEST-Bank SA", "TEST Bank"})
    void anotherLegalFormIsTheSameBank(String name) {
        TestYear year = TestYear.single().document(bank("new", name));
        TestYear before = TestYear.single().document(bank("old", "TEST Bank AG"));

        assertEquals(List.of(), of(items(year, before), "bank_again"));
    }

    @Test
    void anEmployerIsAskedForByItsPerson() {
        TestYear year = TestYear.couple().document(salary("job").issuer("TEST Job A").build());
        TestYear before =
                TestYear.couple()
                        .document(salary("old").issuer("TEST Job A").build())
                        .document(ofPartner("other", "salary_certificate", "TEST Job A"));

        ChecklistItem again = only(year, before, "salary_again");

        assertEquals(Optional.of(TestYear.PARTNER), again.personId());
        assertEquals(Optional.of("TEST Job A"), again.issuer());
        assertTrue(again.seenInPreviousYear());
    }

    @ParameterizedTest
    @CsvSource({
        "health_costs, medical_bill",
        "health_costs, health_costs_overview",
        "pillar3a, pillar3a_certificate",
        "family_allowance, family_allowance",
        "debt, debt_statement",
        "life_insurance, life_insurance_value",
        "donations, donation_receipt",
        "education, education_cost",
        "transport, transport_pass"
    })
    void aPaperOfTheLastYearIsAskedForUntilItIsHere(String row, String type) {
        TestYear before = TestYear.single().document(paper("same", type).build());

        ChecklistItem missing = only(TestYear.single(), before, row);
        ChecklistItem here = only(before, before, row);

        assertEquals(ItemState.MISSING, missing.state());
        assertEquals(ItemState.PRESENT, here.state());
        assertTrue(missing.seenInPreviousYear() && here.seenInPreviousYear());
        assertEquals(missing.id(), here.id());
        assertEquals(missing.issuer(), here.issuer());
        assertEquals(List.of(), of(items(TestYear.single().facts()), row));
    }

    @Test
    void aHalfYearBeforeAsksOnlyForItsPapers() {
        TestYear before =
                TestYear.single()
                        .document(paper("loan", "debt_statement").build())
                        .document(paper("return", "filed_return").build());

        assertEquals(
                List.of("salary", "bank", "premiums", "debt", "last_decision"),
                rows(items(TestYear.single(), before)));
        assertEquals(
                List.of("debt"),
                rows(
                        items(TestYear.single(), before).stream()
                                .filter(ChecklistItem::seenInPreviousYear)
                                .toList()));
    }

    @Test
    void aFullYearBeforeMarksEachPaperThatIsHereAgain() {
        List<ChecklistItem> items = items(eachRow(), eachRow());

        assertEquals(Set.of("last_return"), missing(items));
        assertTrue(
                items.stream()
                        .filter(item -> item.state() != ItemState.MISSING)
                        .allMatch(ChecklistItem::seenInPreviousYear));
    }

    @Test
    void theReturnAndTheDecisionOfTheLastYearAreAskedForOneAfterTheOther() {
        TestYear before = TestYear.single().document(salary("job").build());
        assertEquals(Set.of("last_return"), last(before));
        assertFalse(only(TestYear.single(), before, "last_return").seenInPreviousYear());

        before.document(paper("return", "filed_return").build());
        assertEquals(Set.of("last_decision"), last(before));

        before.document(paper("decision", "tax_decision").build());
        assertEquals(Set.of(), last(before));
        assertEquals(Set.of(), last(TestYear.single()));
    }

    private static Set<String> last(TestYear before) {
        return missing(items(TestYear.single(), before)).stream()
                .filter(row -> row.startsWith("last_"))
                .collect(Collectors.toSet());
    }

    @Test
    void aPaperWithoutAnIssuerAsksForOnePaperAndNotForAName() {
        TestYear before =
                TestYear.single()
                        .document(bank("old", ""))
                        .document(paper("loan", "debt_statement").issuer("").build());

        assertEquals(List.of(), of(items(TestYear.single(), before), "bank_again"));
        assertEquals(ItemState.MISSING, only(TestYear.single(), before, "debt").state());

        TestYear year = TestYear.single().document(paper("new", "debt_statement").build());
        assertEquals(ItemState.PRESENT, only(year, before, "debt").state());
    }

    /** The core refuses an item with a person that the year does not have. */
    @Test
    void nobodyAsksAPersonWhoIsGone() {
        TestYear before =
                TestYear.couple()
                        .document(ofPartner("job", "salary_certificate", "TEST Job"))
                        .document(ofPartner("pass", "transport_pass", "TEST Bus"));

        List<ChecklistItem> items = items(TestYear.single(), before);

        assertFalse(
                items.stream()
                        .anyMatch(item -> item.personId().equals(Optional.of(TestYear.PARTNER))));
        assertEquals(List.of(), of(items, "salary_again"));
        assertEquals(List.of(), of(items, "transport"));
    }

    @Test
    void aPassThatNamesNobodyIsOfThePersonOfTheLastYear() {
        TestYear before =
                TestYear.couple().document(ofPartner("old", "transport_pass", "TEST Bus"));
        TestYear year =
                TestYear.couple().document(ofNobody(paper("new", "transport_pass").build()));

        ChecklistItem pass = only(year, before, "transport");

        assertEquals(ItemState.TO_CHECK, pass.state());
        assertEquals(Optional.of(TestYear.PARTNER), pass.personId());
    }

    @ParameterizedTest
    @CsvSource({"2027, 0", "2026, 1", "2012, 1", "2011, 0"})
    void childcareIsAskedForOnlyInTheAgeRange(int born, int count) {
        TestYear before = child(born).document(childcare(TestYear.CHILD));
        TestYear working = child(born).document(salary("job").build());

        assertEquals(count, of(items(child(born), before), "childcare").size());
        assertEquals(count, of(items(working.facts()), "childcare").size());
        assertEquals(0, of(items(child(born).facts()), "childcare").size());
    }

    @Test
    void childcareNeedsASalaryOfEachAdult() {
        TestYear year =
                TestYear.couple()
                        .person(TestYear.CHILD, "CHILD", 2020)
                        .document(salary("job").build());
        assertEquals(List.of(), of(items(year.facts()), "childcare"));

        year.document(ofPartner("other", "salary_certificate", "TEST Job"));
        ChecklistItem care = of(items(year.facts()), "childcare").getFirst();

        assertEquals(ItemState.MISSING, care.state());
        assertEquals(Optional.of(TestYear.CHILD), care.personId());
    }

    private static TestYear child(int born) {
        return TestYear.single().person(TestYear.CHILD, "CHILD", born);
    }

    private static DocumentFact childcare(UUID child) {
        return new TestPaper("care", "childcare_statement", child)
                .francs("costs_total", "0.01")
                .build();
    }

    private static DocumentFact bank(String name, String issuer) {
        return paper(name, BANK).issuer(issuer).build();
    }

    private static DocumentFact ofPartner(String name, String type, String issuer) {
        return new TestPaper(name, type, TestYear.PARTNER)
                .francs(ChecklistPapers.keyField(type), "0.01")
                .issuer(issuer)
                .build();
    }

    private static ChecklistItem only(TestYear year, TestYear before, String row) {
        List<ChecklistItem> found = of(items(year, before), row);
        assertEquals(1, found.size(), row);
        return found.getFirst();
    }

    private static List<ChecklistItem> of(List<ChecklistItem> items, String row) {
        return items.stream().filter(item -> item.nameKey().equals(PREFIX + row)).toList();
    }

    private static List<String> rows(List<ChecklistItem> items) {
        return items.stream().map(item -> item.nameKey().substring(PREFIX.length())).toList();
    }

    private static Set<String> missing(List<ChecklistItem> items) {
        return Set.copyOf(
                rows(items.stream().filter(item -> item.state() == ItemState.MISSING).toList()));
    }
}
