package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.OverviewPapers.overview;
import static docvault.pack.chzhtax.rules.OverviewPapers.totals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ItemState;
import docvault.pack.api.Overview;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-02, T-PAC-04: a name of an issuer that nobody checked can be each name (docs/spec/07,
 * sections 8.2, 9.1 and 11).
 */
@Covers({"FR-30", "FR-80", "FR-87"})
class IssuerCheckTest {

    private static final BigDecimal BOTH = new BigDecimal("0.02");

    @ParameterizedTest
    @CsvSource({
        "salary_certificate, net_salary",
        "pillar3a_certificate, paid_ordinary",
        "insurance_premium, amount"
    })
    void oneCheckedNameOfTwoIsNotEnough(String type, String field) {
        assertOpen(
                paper("1", type, field, "TEST aaa", true),
                paper("2", type, field, "TEST bbb", false));
        assertOpen(
                paper("1", type, field, "TEST aaa", false),
                paper("2", type, field, "TEST bbb", true));
    }

    @ParameterizedTest
    @CsvSource({
        "salary_certificate, net_salary",
        "pillar3a_certificate, paid_ordinary",
        "insurance_premium, amount"
    })
    void twoUncheckedNamesAreNoProof(String type, String field) {
        assertOpen(
                paper("1", type, field, "TEST aaa", false),
                paper("2", type, field, "TEST bbb", false));
    }

    @ParameterizedTest
    @CsvSource({
        "salary_certificate, net_salary, income_work",
        "pillar3a_certificate, paid_ordinary, deduction_provision",
        "insurance_premium, amount, insurance"
    })
    void twoCheckedNamesCountBoth(String type, String field, String section) {
        Overview found =
                overview(
                        paper("1", type, field, "TEST aaa", true),
                        paper("2", type, field, "TEST bbb", true));

        assertEquals(Map.of(section, BOTH), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    /** In no total, and counted, so a person sees that there is something to do. */
    private static void assertOpen(DocumentFact one, DocumentFact other) {
        Overview found = overview(one, other);

        assertEquals(Map.of(), totals(found));
        assertEquals(2, found.uncheckedValues());
    }

    /** With no second paper the name decides nothing. */
    @Test
    void onePaperCountsAlsoWithoutACheckedName() {
        Overview found = overview(salary("1", "TEST aaa", false).build());

        assertEquals(Map.of("income_work", new BigDecimal("0.01")), totals(found));
        assertEquals(0, found.uncheckedValues());
    }

    /** What is checked on the papers can prove it without the names. */
    @Test
    void twoPersonsOrTwoNumbersTellTwoPapersApartWithoutTheNames() {
        Overview couple =
                overview(
                        salary("1", "TEST aaa", false).build(),
                        named("2", "salary_certificate", TestYear.PARTNER, "TEST bbb", false)
                                .francs("net_salary", "0.01")
                                .build());
        assertEquals(Map.of("income_work", BOTH), totals(couple));
        assertEquals(0, couple.uncheckedValues());

        Overview bills = overview(bill("1", "TEST aaa", "TEST-1"), bill("2", "TEST bbb", "TEST-2"));
        assertEquals(Map.of("insurance", BOTH), totals(bills));
        assertEquals(0, bills.uncheckedValues());
    }

    /** One bill with its number, and a wrong reading of the name on the copy. */
    @Test
    void anEqualNumberUnderAnUncheckedNameIsOneBill() {
        Overview found = overview(bill("1", "TEST aaa", "TEST-1"), bill("2", "TEST bbb", "TEST-1"));

        assertEquals(Map.of(), totals(found));
        assertEquals(2, found.uncheckedValues());
    }

    @Test
    void theGuideAsksAboutTwoPapersUntilBothNamesAreChecked() {
        GuideField open = sideJobs(false);
        assertEquals(GuideFieldState.NEEDS_CHECK, open.state());
        assertEquals(Optional.of(GuideNotes.PAPER_TWICE), open.noteKey());

        assertEquals(GuideFieldState.READY, sideJobs(true).state());
    }

    /** A wrong name can answer the question for a paper of another issuer. */
    @Test
    void theChecklistAsksForTheNameOnlyWhereItComparesNames() {
        List<String> toCheck =
                ChecklistPapers.rowsWithPapers().stream()
                        .filter(row -> stateWithoutName(row).equals(ItemState.TO_CHECK.name()))
                        .map(ChecklistRow::id)
                        .toList();

        assertEquals(List.of("salary", "bank", "pillar3a", "debt", "life_insurance"), toCheck);
    }

    /** One bank is here, and the name of the other one was read on its paper. */
    @Test
    void aWrongNameThatAnswersAQuestionIsNotSilent() {
        TestYear before = TestYear.single().document(bank("old", "TEST aaa", true));
        TestYear year = TestYear.single().document(bank("new", "TEST aaa", false));

        List<String> questions =
                ChecklistPapers.itemsOf(ChecklistPapers.items(year, before), "bank_again").stream()
                        .map(item -> item.state().name())
                        .toList();
        assertEquals(List.of(), questions);
        assertEquals(
                ItemState.TO_CHECK, ChecklistPapers.only(year, before, "bank").state(), "visible");
    }

    private static String stateWithoutName(ChecklistRow row) {
        String type = row.types().getFirst();
        boolean isOfAChild = row.id().equals("childcare");
        DocumentFact paper =
                named("1", type, isOfAChild ? TestYear.CHILD : TestYear.PRIMARY, "TEST aaa", false)
                        .francs(ChecklistPapers.keyField(type), "0.01")
                        .build();
        TestYear year = isOfAChild ? ChecklistPapers.withChild(2020) : TestYear.single();
        return ChecklistPapers.state(year.document(paper).facts(), row.id());
    }

    private static GuideField sideJobs(boolean isChecked) {
        TestYear year =
                TestYear.couple()
                        .document(sideJob("1", "TEST aaa", isChecked))
                        .document(sideJob("2", "TEST bbb", true));
        return IncomePapers.guide(year).get("income.102");
    }

    private static DocumentFact sideJob(String name, String issuer, boolean isChecked) {
        return salary(name, issuer, isChecked).word("side_job", ValueType.YES_NO, "true").build();
    }

    private static DocumentFact paper(
            String name, String type, String field, String issuer, boolean isChecked) {
        return named(name, type, TestYear.PRIMARY, issuer, isChecked).francs(field, "0.01").build();
    }

    private static DocumentFact bank(String name, String issuer, boolean isChecked) {
        return paper(name, "bank_tax_statement", "tax_value_total", issuer, isChecked);
    }

    private static DocumentFact bill(String name, String issuer, String number) {
        return named(name, "insurance_premium", TestYear.PRIMARY, issuer, false)
                .francs("amount", "0.01")
                .word("invoice_number", ValueType.IDENTIFIER, number)
                .build();
    }

    private static TestPaper salary(String name, String issuer, boolean isChecked) {
        return named(name, "salary_certificate", TestYear.PRIMARY, issuer, isChecked)
                .francs("net_salary", "0.01");
    }

    private static TestPaper named(
            String name, String type, UUID person, String issuer, boolean isChecked) {
        TestPaper paper = new TestPaper(name, type, person).issuer(issuer);
        return isChecked ? paper : paper.uncheckedIssuer();
    }
}
