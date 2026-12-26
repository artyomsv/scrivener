package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.ChecklistPapers.PREFIX;
import static docvault.pack.chzhtax.rules.ChecklistPapers.eachRow;
import static docvault.pack.chzhtax.rules.ChecklistPapers.items;
import static docvault.pack.chzhtax.rules.ChecklistPapers.ofNobody;
import static docvault.pack.chzhtax.rules.ChecklistPapers.paper;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The person and the issuer of an item of the checklist (docs/spec/07, section 8.2). */
@Covers("FR-30")
class ChecklistNamesTest {

    @Test
    void eachMissingPaperNamesItsPerson() {
        List<Optional<UUID>> both =
                List.of(Optional.of(TestYear.PRIMARY), Optional.of(TestYear.PARTNER));
        YearFacts couple = TestYear.couple().facts();

        assertEquals(both, persons(couple, "salary"));
        assertEquals(both, persons(couple, "premiums"));
        assertEquals(List.of(Optional.empty()), persons(couple, "bank"));
    }

    /** The ID of these items uses the first person, but the paper is not only of this person. */
    @Test
    void onlyARowPerPersonOrIssuerHasANameInIt() {
        for (ChecklistItem item : items(eachRow().facts())) {
            ChecklistRow row =
                    ChecklistRow.ALL.stream()
                            .filter(known -> item.nameKey().equals(PREFIX + known.id()))
                            .findFirst()
                            .orElseThrow();
            assertEquals(row.hasPersons(), item.personId().isPresent(), row.id());
            assertEquals(row.hasIssuers(), item.issuer().isPresent(), row.id());
        }
    }

    @Test
    void thePaperOfTheChildNamesTheChild() {
        assertEquals(List.of(Optional.of(TestYear.CHILD)), persons(eachRow().facts(), "childcare"));
    }

    @Test
    void theIssuerIsTheOneOnTheFirstPaper() {
        YearFacts facts =
                TestYear.single()
                        .document(paper("one", "debt_statement").issuer("TEST Bänk AG").build())
                        .document(paper("two", "debt_statement").issuer("TEST Bank").build())
                        .facts();

        ChecklistItem debt = items(facts).getLast();

        assertEquals(2, debt.documentIds().size());
        String first =
                facts.documents().stream()
                        .filter(paper -> paper.documentId().equals(debt.documentIds().getFirst()))
                        .findFirst()
                        .flatMap(paper -> paper.issuer())
                        .orElseThrow();
        assertEquals(Optional.of(first), debt.issuer());
        assertEquals(Optional.empty(), debt.personId());
    }

    /** The item is there for a check, and it does not say that the paper is of the first person. */
    @Test
    void aPaperThatNamesNobodyGetsNoPerson() {
        YearFacts facts =
                TestYear.couple()
                        .document(ofNobody(paper("saved", "pillar3a_certificate").build()))
                        .facts();

        assertEquals(List.of(Optional.empty()), persons(facts, "pillar3a"));
    }

    private static List<Optional<UUID>> persons(YearFacts facts, String row) {
        return items(facts).stream()
                .filter(item -> item.nameKey().equals(PREFIX + row))
                .map(ChecklistItem::personId)
                .toList();
    }
}
