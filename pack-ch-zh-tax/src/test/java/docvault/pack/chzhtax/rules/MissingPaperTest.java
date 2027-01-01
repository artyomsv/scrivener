package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChecklistPapers.eachRow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Finding;
import docvault.pack.api.ItemState;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-AGT-07: one question for each missing paper (docs/spec/07, section 9.3). */
@Covers("FR-66")
class MissingPaperTest {

    private static final ZurichTaxPack PACK = new ZurichTaxPack();

    /** The page puts the question beside the item, so both have the same end of the ID. */
    @Test
    void eachMissingItemOfTheChecklistHasOneQuestion() {
        YearFacts empty = TestYear.couple().facts();
        for (Optional<YearFacts> previous : List.of(Optional.<YearFacts>empty(), lastYear())) {
            List<ChecklistItem> missing =
                    PACK.checklist(empty, previous).stream()
                            .filter(item -> item.state() == ItemState.MISSING)
                            .toList();
            List<Finding> found = PACK.findings(empty, previous);

            assertFalse(missing.isEmpty());
            assertEquals(
                    missing.stream().map(item -> asFinding(item.id())).sorted().toList(),
                    found.stream().map(Finding::id).sorted().toList());
            assertEquals(
                    missing.stream().map(item -> asFinding(item.nameKey())).toList(),
                    found.stream().map(Finding::textKey).toList());
        }
    }

    private static String asFinding(String item) {
        return item.replace("ch-zh-tax.check.", "ch-zh-tax.find.missing_");
    }

    private static Optional<YearFacts> lastYear() {
        YearFacts year = eachRow().facts();
        return Optional.of(new YearFacts(2025, year.persons(), year.documents()));
    }

    @Test
    void aPaperThatIsHereGivesNoQuestion() {
        TestYear year = TestYear.single().document(ChecklistPapers.salary("job").build());

        assertEquals(
                List.of("missing_bank", "missing_premiums"),
                questions(PACK.findings(year.facts(), Optional.empty())));
    }

    /** A paper that waits for a check is not missing. */
    @Test
    void anUncheckedPaperGivesNoQuestion() {
        DocumentFact paper = OverviewPapers.unchecked(ChecklistPapers.salary("job").build());
        TestYear year = TestYear.single().document(paper);

        assertEquals(
                List.of("missing_bank", "missing_premiums"),
                questions(PACK.findings(year.facts(), Optional.empty())));
    }

    @Test
    void aMissingPaperNamesTheOneOfTheYearBefore() {
        DocumentFact old = ChecklistPapers.paper("old", "education_cost").build();
        YearFacts before = new YearFacts(2025, TestYear.single().facts().persons(), List.of(old));
        List<Finding> found = PACK.findings(TestYear.single().facts(), Optional.of(before));

        Finding education =
                found.stream()
                        .filter(finding -> finding.textKey().endsWith("missing_education"))
                        .findFirst()
                        .orElseThrow();
        assertEquals("MISSING_PAPER", education.kind());
        assertEquals(List.of(old.documentId()), education.documentIds());
        assertEquals(List.of(), education.valueIds());
        assertEquals(List.of(), found.getFirst().documentIds());
    }

    @Test
    void theMissingPapersStandBeforeTheChangesInAnyOrderOfTheFacts() {
        BigDecimal high = BigDecimal.valueOf(FindingRules.LARGE_FRANCS + 1L);
        List<DocumentFact> papers = new ArrayList<>();
        for (String type : List.of("debt_statement", "donation_receipt", "childcare_statement")) {
            papers.add(
                    new TestPaper(type, type, TestYear.PRIMARY)
                            .francs(ChecklistPapers.keyField(type), high.toPlainString())
                            .francs(type.equals("debt_statement") ? "interest" : "other", "0.00")
                            .build());
        }
        DocumentFact bank =
                ChecklistPapers.paper("bank", "bank_tax_statement")
                        .francs("income_a", "0.00")
                        .francs("income_b", "0.00")
                        .build();
        List<Finding> found = findings(papers, bank);

        assertEquals(
                List.of("MISSING_PAPER", "LARGE_CHANGE"),
                found.stream().map(Finding::kind).distinct().toList());
        assertEquals(
                List.of(
                        "new_or_gone_deduction_children",
                        "new_or_gone_deduction_other",
                        "new_or_gone_debts"),
                questions(found).stream().filter(id -> id.startsWith("new")).toList());
        Collections.reverse(papers);
        assertEquals(found, findings(papers, bank));
    }

    private static List<Finding> findings(List<DocumentFact> papers, DocumentFact both) {
        TestYear year = TestYear.single().document(both);
        List<DocumentFact> before = Stream.concat(papers.stream(), Stream.of(both)).toList();
        return PACK.findings(
                year.facts(), Optional.of(new YearFacts(2025, year.facts().persons(), before)));
    }

    /** Without the hash of person and issuer. */
    private static List<String> questions(List<Finding> found) {
        return found.stream()
                .map(finding -> finding.textKey().substring(FindingRules.PREFIX.length()))
                .toList();
    }
}
