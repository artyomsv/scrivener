package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.service.document.TestPapers.Paper;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.search.CatalogueEntry;
import docvault.service.search.CatalogueEntry.Attribute;
import docvault.service.search.CatalogueEntry.Duplicate.Decision;
import docvault.service.search.CatalogueEntry.Value;
import docvault.service.search.TestIndexes;
import docvault.service.search.VaultIndexes;
import docvault.service.session.TestMemory;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.vault.VaultContentV1.Role;
import docvault.service.vault.dao.VaultRef;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Each rule of docs/spec/05, section 12.1. */
@Covers({"FR-26", "FR-27", "FR-87"})
class YearFactsBuilderTest {

    private static final int YEAR = 1970;

    static final Person FIRST =
            new Person(TestPapers.id(1), "TEST-A", Role.PRIMARY, Optional.of(YEAR));
    static final Person SECOND =
            new Person(TestPapers.id(2), "TEST-B", Role.CHILD, Optional.empty());

    private static final List<Person> ONE = List.of(FIRST);
    private static final List<Person> TWO = List.of(FIRST, SECOND);

    @Test
    void thePaperAndItsValuesComeWithAllTheirFields() {
        Optional<Money> cent = Optional.of(new Money(new BigDecimal("0.01"), "CHF"));
        Value value =
                new Value(
                        TestPapers.id(20),
                        "TEST-field",
                        ValueType.MONEY,
                        "0.01",
                        cent,
                        ValueState.CHECKED,
                        false,
                        false,
                        Optional.of(SECOND.personId()),
                        Optional.of(3));

        YearPapers papers = build(TWO, new Paper(10).with(value).entry());

        List<PersonFact> persons =
                List.of(
                        new PersonFact(FIRST.personId(), "PRIMARY", Optional.of(YEAR)),
                        new PersonFact(SECOND.personId(), "CHILD", Optional.empty()));
        assertEquals(
                new YearPapers(new YearFacts(YEAR, persons, List.of(fullPaper(cent))), 0, 0, 0),
                papers);
    }

    private static DocumentFact fullPaper(Optional<Money> money) {
        ValueFact fact =
                new ValueFact(
                        TestPapers.id(20),
                        "TEST-field",
                        ValueType.MONEY,
                        "0.01",
                        money,
                        ValueState.CHECKED,
                        Optional.of(SECOND.personId()),
                        Optional.of(3));
        return new DocumentFact(
                TestPapers.id(10),
                "TEST-type",
                Optional.of(FIRST.personId()),
                Optional.of("TEST-issuer"),
                false,
                List.of(fact));
    }

    /** Only for a pack that compares two names. The amounts of the paper stay checked. */
    @Test
    void aPackKnowsIfAPersonCheckedTheIssuer() {
        Optional<String> name = Optional.of("TEST-issuer");
        assertIssuer(name, true, attribute(name, ValueState.CHECKED, false));
        assertIssuer(name, false, attribute(name, ValueState.CHECKED, true));
        assertIssuer(name, false, attribute(name, ValueState.MACHINE, false));
        assertIssuer(name, false, attribute(name, ValueState.UNCLEAR, false));
        Optional<String> none = Optional.empty();
        assertIssuer(none, true, attribute(none, ValueState.CHECKED, false));
        assertIssuer(none, false, Optional.empty());
    }

    private static Optional<Attribute<String>> attribute(
            Optional<String> name, ValueState state, boolean differs) {
        return Optional.of(new Attribute<>(name, state, differs));
    }

    private static void assertIssuer(
            Optional<String> name, boolean isChecked, Optional<Attribute<String>> issuer) {
        Paper paper = new Paper(10).with(TestPapers.value(20, ValueState.CHECKED, false));

        DocumentFact fact = build(ONE, paper.entryOf(issuer)).facts().documents().getFirst();

        assertEquals(name, fact.issuer());
        assertEquals(isChecked, fact.issuerChecked(), issuer::toString);
        assertEquals(ValueState.CHECKED, fact.values().getFirst().state());
    }

    /** A person confirmed that the last one has no year, so nobody must look at it again. */
    @Test
    void onlyThePapersOfTheYearAreInTheFacts() {
        YearPapers papers =
                build(
                        ONE,
                        new Paper(10).entry(),
                        new Paper(11).year(YEAR + 1, ValueState.CHECKED).entry(),
                        new Paper(12).withoutYear(Optional.of(ValueState.CHECKED)).entry());

        assertPapers(papers, 0, 0, 10);
        assertEquals(0, papers.withoutYear());
    }

    @Test
    void aBlockedUploadIsNotInTheFacts() {
        YearPapers papers =
                build(
                        ONE,
                        new Paper(10).reading(ReadingState.BLOCKED).entry(),
                        new Paper(11).reading(ReadingState.FAILED).entry());

        assertPapers(papers, 0, 0, 11);
    }

    @Test
    void aPaperWithAnOpenQuestionIsLeftOutAndCounted() {
        YearPapers papers =
                build(
                        ONE,
                        new Paper(10).entry(),
                        new Paper(11).duplicateOf(10, Optional.empty()).entry());

        assertPapers(papers, 1, 0, 10);
    }

    @Test
    void theSamePaperIsLeftOutAndADifferentOneCounts() {
        YearPapers papers =
                build(
                        ONE,
                        new Paper(10).entry(),
                        new Paper(11).duplicateOf(10, Optional.of(Decision.SAME)).entry(),
                        new Paper(12).duplicateOf(10, Optional.of(Decision.DIFFERENT)).entry());

        assertPapers(papers, 0, 0, 10, 12);
    }

    /** The question of another year does not disturb this one. */
    @Test
    void anOpenQuestionCountsOnlyInTheYearOfItsPaper() {
        YearPapers papers =
                build(
                        ONE,
                        new Paper(10).entry(),
                        new Paper(11)
                                .year(YEAR + 1, ValueState.CHECKED)
                                .duplicateOf(10, Optional.empty())
                                .entry());

        assertPapers(papers, 0, 0, 10);
    }

    /** It can be of this year, so each year shows it. */
    @Test
    void aPaperWhoseYearNobodyKnowsIsCounted() {
        Paper unknown = new Paper(11).withoutYear(Optional.empty());

        YearPapers papers =
                build(
                        ONE,
                        new Paper(10).entry(),
                        unknown.entry(),
                        new Paper(12).withoutYear(Optional.of(ValueState.UNCLEAR)).entry(),
                        new Paper(13)
                                .withoutYear(Optional.empty())
                                .duplicateOf(10, Optional.empty())
                                .entry(),
                        new Paper(14)
                                .withoutYear(Optional.empty())
                                .duplicateOf(10, Optional.of(Decision.SAME))
                                .entry(),
                        new Paper(15)
                                .withoutYear(Optional.empty())
                                .reading(ReadingState.BLOCKED)
                                .entry());

        assertPapers(papers, 0, 0, 10);
        assertEquals(3, papers.withoutYear());
    }

    /** A newer reading found a year, so the paper is a question again. */
    @Test
    void aConfirmedPaperWithoutAYearCountsAgainWhenAReadingDiffers() {
        YearPapers papers =
                build(ONE, new Paper(10).entry(), new Paper(11).differingNoYear().entry());

        assertPapers(papers, 0, 0, 10);
        assertEquals(1, papers.withoutYear());
    }

    /** No type found, or a person said that there is none. */
    @Test
    void aPaperWithoutATypeIsLeftOutAndCounted() {
        YearPapers papers =
                build(
                        ONE,
                        new Paper(10).entry(),
                        new Paper(11).withoutType(Optional.of(ValueState.UNCLEAR)).entry(),
                        new Paper(12).withoutType(Optional.of(ValueState.CHECKED)).entry(),
                        new Paper(13).withoutType(Optional.empty()).entry());

        assertPapers(papers, 0, 3, 10);
    }

    /** One paper is one question of the page, and the first one is that of the duplicate. */
    @Test
    void aPaperIsCountedOnlyOnce() {
        YearPapers papers =
                build(
                        ONE,
                        new Paper(10).entry(),
                        new Paper(11)
                                .withoutType(Optional.empty())
                                .duplicateOf(10, Optional.empty())
                                .entry());

        assertPapers(papers, 1, 0, 10);
    }

    @Test
    void aDismissedValueIsNotInTheFacts() {
        YearPapers papers =
                build(
                        ONE,
                        new Paper(10)
                                .with(TestPapers.value(20, ValueState.CHECKED, true))
                                .with(TestPapers.value(21, ValueState.CHECKED, false))
                                .entry());

        assertEquals(List.of(TestPapers.id(21)), valuesOf(papers).map(ValueFact::valueId).toList());
    }

    @Test
    void theSameContentInAnotherOrderGivesTheSameFacts() {
        Value a = TestPapers.value(20, ValueState.CHECKED, false);
        Value b = TestPapers.value(21, ValueState.MACHINE, false);
        CatalogueEntry other = new Paper(11).entry();

        YearPapers papers = build(ONE, new Paper(10).with(a).with(b).entry(), other);

        assertPapers(papers, 0, 0, 10, 11);
        assertEquals(papers, build(ONE, other, new Paper(10).with(b).with(a).entry()));
    }

    /** Both vaults are open in the same service. */
    @Test
    void theFactsNeverHoldAPaperOfAnotherVault() {
        try (TestMemory memory = new TestMemory(2)) {
            VaultRef a = memory.open();
            VaultRef b = memory.open();
            VaultIndexes indexes = TestIndexes.of(a, b);
            add(memory, indexes, a, new Paper(10).entry());
            add(memory, indexes, b, new Paper(11).entry());
            YearFactsBuilder builder = new YearFactsBuilder(indexes);

            assertPapers(of(memory, builder, a), 0, 0, 10);
            assertPapers(of(memory, builder, b), 0, 0, 11);
        }
    }

    @Test
    void theTextOfTheAnswerShowsNoContent() {
        String text = build(ONE, new Paper(10).entry()).toString();

        assertFalse(text.contains("TEST") || text.contains("1970"), text);
    }

    private static void add(
            TestMemory memory, VaultIndexes indexes, VaultRef vault, CatalogueEntry paper) {
        memory.vaults.withVault(
                vault.id(),
                (tx, ref, open) -> {
                    indexes.of(open).update(List.of(paper), List.of());
                    return paper;
                });
    }

    private static YearPapers of(TestMemory memory, YearFactsBuilder builder, VaultRef vault) {
        return memory.vaults.withVault(vault.id(), (tx, ref, open) -> builder.of(open, ONE, YEAR));
    }

    static YearPapers build(List<Person> persons, CatalogueEntry... papers) {
        return YearFactsBuilder.build(List.of(papers), persons, YEAR);
    }

    static Stream<ValueFact> valuesOf(YearPapers papers) {
        return papers.facts().documents().stream().flatMap(paper -> paper.values().stream());
    }

    static void assertPapers(
            YearPapers papers, int openDuplicates, int withoutType, int... numbers) {
        assertEquals(
                Arrays.stream(numbers).mapToObj(TestPapers::id).toList(),
                papers.facts().documents().stream().map(DocumentFact::documentId).toList());
        assertEquals(openDuplicates, papers.openDuplicates());
        assertEquals(withoutType, papers.withoutType());
    }
}
