package docvault.service.document;

import static docvault.service.document.YearFactsBuilderTest.FIRST;
import static docvault.service.document.YearFactsBuilderTest.SECOND;
import static docvault.service.document.YearFactsBuilderTest.build;
import static docvault.service.document.YearFactsBuilderTest.valuesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.service.document.TestPapers.Paper;
import docvault.service.search.CatalogueEntry.Value;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Whose name a value has in the facts (docs/spec/05, section 12.1). For the pack, two amounts of
 * one paper need two names.
 */
@Covers("FR-87")
class YearValuePersonTest {

    private static final Optional<UUID> OF_THE_PAPER = Optional.of(FIRST.personId());

    @Test
    void aNameThatIsEqualToThePersonOfThePaperStays() {
        assertEquals(OF_THE_PAPER, nameInTheFacts(TestPapers.ofPerson(20, 1)));
    }

    /** It can be the total of all persons, so the facts must not give it a name. */
    @Test
    void aValueWithoutANameStaysWithoutOne() {
        assertEquals(
                Optional.empty(), nameInTheFacts(TestPapers.value(20, ValueState.CHECKED, false)));
    }

    private static Optional<UUID> nameInTheFacts(Value value) {
        YearPapers papers = build(List.of(FIRST, SECOND), new Paper(10).with(value).entry());
        DocumentFact paper = papers.facts().documents().getFirst();
        assertEquals(OF_THE_PAPER, paper.personId());
        return valuesOf(papers).map(ValueFact::personId).findFirst().orElseThrow();
    }
}
