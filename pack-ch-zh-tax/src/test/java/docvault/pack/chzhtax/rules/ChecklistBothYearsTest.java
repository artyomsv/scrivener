package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChecklistPapers.items;
import static docvault.pack.chzhtax.rules.ChecklistPapers.itemsOf;
import static docvault.pack.chzhtax.rules.ChecklistPapers.ofNobody;
import static docvault.pack.chzhtax.rules.ChecklistPapers.ofPartner;
import static docvault.pack.chzhtax.rules.ChecklistPapers.only;
import static docvault.pack.chzhtax.rules.ChecklistPapers.paper;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.ItemState;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Papers that name nobody or no issuer, in this year or in the last (docs/spec/07, 8.2). */
@Covers({"FR-30", "FR-33"})
class ChecklistBothYearsTest {

    private static final String SALARY = "salary_certificate";
    private static final String PILLAR = "pillar3a_certificate";
    private static final String PASS = "transport_pass";
    private static final String DEBT = "debt_statement";

    @Test
    void aCertificateThatNamesNobodyCanBeOfThePartner() {
        TestYear before = TestYear.couple().document(ofPartner("old", SALARY, "TEST Job A"));

        assertEquals(
                List.of(), again(TestYear.couple().document(nobody(SALARY, "TEST Job A")), before));
        // Of another employer it is not the one that is missing.
        assertEquals(
                List.of(Optional.of(TestYear.PARTNER)),
                again(TestYear.couple().document(nobody(SALARY, "TEST Job B")), before));
    }

    @Test
    void aCertificateThatNamesNobodyCanBeOfBothAtOneEmployer() {
        TestYear before =
                TestYear.couple()
                        .document(ofPartner("old", SALARY, "TEST Job A"))
                        .document(paper("own", SALARY).issuer("TEST Job A").build());

        assertEquals(
                List.of(), again(TestYear.couple().document(nobody(SALARY, "TEST Job A")), before));
        assertEquals(2, again(TestYear.couple(), before).size());
    }

    private static List<Optional<UUID>> again(TestYear year, TestYear before) {
        return itemsOf(items(year, before), "salary_again").stream()
                .map(ChecklistItem::personId)
                .toList();
    }

    @Test
    void aPassThatNamesNobodyIsOfThePersonOfTheLastYear() {
        TestYear before = TestYear.couple().document(ofPartner("old", PASS, "TEST Bus"));
        TestYear year = TestYear.couple().document(nobody(PASS, "TEST Bus"));

        ChecklistItem pass = only(year, before, "transport");

        assertEquals(ItemState.TO_CHECK, pass.state());
        assertEquals(Optional.of(TestYear.PARTNER), pass.personId());
    }

    /** Two papers of this year answer two of the last, whoever of the two each one is of. */
    @ParameterizedTest
    @CsvSource({"pillar3a, pillar3a_certificate", "salary_again, salary_certificate"})
    void twoPapersThatNameNobodyAnswerTheOnesOfBothPersons(String row, String type) {
        TestYear before =
                TestYear.couple()
                        .document(ofPartner("old", type, "TEST Issuer"))
                        .document(nobody(type, "TEST Issuer"));
        TestYear year =
                TestYear.couple()
                        .document(ofNobody(own("one", type, "TEST Issuer")))
                        .document(ofNobody(own("two", type, "TEST Issuer")));

        assertEquals(0, missing(year, before, row));
        assertEquals(2, missing(TestYear.couple(), before, row));
    }

    @ParameterizedTest
    @CsvSource({"transport, transport_pass", "pillar3a, pillar3a_certificate"})
    void aPaperOfThePartnerAnswersOneOfTheLastYearThatNamedNobody(String row, String type) {
        TestYear before = TestYear.couple().document(nobody(type, "TEST Issuer"));
        TestYear year = TestYear.couple().document(ofPartner("new", type, "TEST Issuer"));

        ChecklistItem item = only(year, before, row);

        assertEquals(ItemState.PRESENT, item.state());
        assertEquals(Optional.of(TestYear.PARTNER), item.personId());
        assertTrue(item.seenInPreviousYear());
        assertEquals(ItemState.MISSING, only(TestYear.couple(), before, row).state());
    }

    /** It may be the missing one. Nobody can know it, and a forgotten paper costs more. */
    @ParameterizedTest
    @CsvSource({
        "salary_again, salary_certificate",
        "bank_again, bank_tax_statement",
        "debt, debt_statement"
    })
    void aPaperWithoutAnIssuerDoesNotAnswerAName(String row, String type) {
        TestYear before = TestYear.single().document(own("old", type, "TEST A"));
        TestYear year = TestYear.single().document(own("new", type, ""));

        ChecklistItem missing =
                itemsOf(items(year, before), row).stream()
                        .filter(item -> item.state() == ItemState.MISSING)
                        .findFirst()
                        .orElseThrow();

        assertEquals(Optional.of("TEST A"), missing.issuer());
    }

    @ParameterizedTest
    @ValueSource(strings = {SALARY, "bank_tax_statement"})
    void aPaperOfTheLastYearWithoutAnIssuerIsNotAskedForByName(String type) {
        TestYear before = TestYear.single().document(own("old", type, ""));

        assertEquals(List.of(), itemsOf(items(TestYear.single(), before), "salary_again"));
        assertEquals(List.of(), itemsOf(items(TestYear.single(), before), "bank_again"));
    }

    @ParameterizedTest
    @CsvSource({
        "debt, debt_statement",
        "life_insurance, life_insurance_value",
        "pillar3a, pillar3a_certificate"
    })
    void onlyANewIssuerAnswersAPaperWithoutOne(String row, String type) {
        TestYear before =
                TestYear.single()
                        .document(own("unknown", type, ""))
                        .document(own("b", type, "TEST Bank B"));
        DocumentFact same = own("same", type, "TEST Bank B");

        assertEquals(1, missing(TestYear.single().document(same), before, row));
        assertEquals(
                0,
                missing(
                        TestYear.single().document(same).document(own("c", type, "TEST Bank C")),
                        before,
                        row));
        assertEquals(
                0,
                missing(
                        TestYear.single().document(same).document(own("d", type, "")),
                        before,
                        row));
        assertEquals(2, missing(TestYear.single(), before, row));
    }

    /** A paper of the partner is not the one of the first person. */
    @Test
    void aNewIssuerOfAnotherPersonAnswersNothing() {
        TestYear before = TestYear.couple().document(own("old", PILLAR, ""));
        TestYear year = TestYear.couple().document(ofPartner("new", PILLAR, "TEST Bank C"));

        assertEquals(1, missing(year, before, "pillar3a"));
        assertEquals(
                0,
                missing(
                        TestYear.couple().document(nobody(PILLAR, "TEST Bank C")),
                        before,
                        "pillar3a"));
    }

    @Test
    void anotherLegalFormOfADebtIsNoSecondItem() {
        TestYear before = TestYear.single().document(own("old", DEBT, "TEST Zuerich S.A."));
        TestYear year = TestYear.single().document(own("new", DEBT, "TEST Zürich SA"));

        assertEquals(ItemState.PRESENT, only(year, before, "debt").state());
    }

    @Test
    void theChildcarePaperOfAChildWhoLeftAsksForNoOtherChild() {
        UUID gone = TestYear.id("TEST-gone");
        TestYear before =
                withChild().person(gone, "CHILD", 2019).document(childcare(TestYear.PRIMARY, gone));

        assertEquals(0, missing(withChild(), before, "childcare"));
    }

    @Test
    void aChildcarePaperThatNamesNoChildAsksForEachChild() {
        TestYear before = withChild().document(childcare(TestYear.PRIMARY, null));
        TestYear ofPartner = TestYear.couple().document(childcare(TestYear.PARTNER, null));

        assertEquals(2, missing(withTwoChildren(), before, "childcare"));
        // Also when this parent is gone.
        assertEquals(2, missing(withTwoChildren(), ofPartner, "childcare"));
    }

    /** Nobody can say if it was a child. So it is asked once too often, and not once too few. */
    @Test
    void aPersonThatNoYearKnowsIsNoChild() {
        TestYear before = TestYear.single().document(childcare(TestYear.id("TEST-removed"), null));

        assertEquals(2, missing(withTwoChildren(), before, "childcare"));
    }

    private static TestYear withTwoChildren() {
        return withChild().person(TestYear.id("TEST-second"), "CHILD", 2021);
    }

    private static TestYear withChild() {
        return TestYear.single().person(TestYear.CHILD, "CHILD", 2020);
    }

    private static DocumentFact childcare(UUID parent, UUID child) {
        return new TestPaper("care", "childcare_statement", parent)
                .francs("costs_total", "0.01", child)
                .build();
    }

    private static long missing(TestYear year, TestYear before, String row) {
        return itemsOf(items(year, before), row).stream()
                .filter(item -> item.state() == ItemState.MISSING)
                .count();
    }

    private static DocumentFact own(String name, String type, String issuer) {
        return paper(name, type).issuer(issuer).build();
    }

    private static DocumentFact nobody(String type, String issuer) {
        return ofNobody(own("nobody", type, issuer));
    }
}
