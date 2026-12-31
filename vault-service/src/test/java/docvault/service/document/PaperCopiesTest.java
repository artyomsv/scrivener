package docvault.service.document;

import static docvault.service.document.YearFactsBuilderTest.FIRST;
import static docvault.service.document.YearFactsBuilderTest.SECOND;
import static docvault.service.document.YearFactsBuilderTest.assertPapers;
import static docvault.service.document.YearFactsBuilderTest.build;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.ValueState;
import docvault.service.document.TestPapers.Paper;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.search.CatalogueEntry;
import docvault.service.search.CatalogueEntry.Duplicate.Decision;
import docvault.service.vault.VaultContentV1.Person;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Exactly one of several copies counts, also when the first paper is gone (05, 11.3). */
@Covers({"FR-26", "FR-27", "FR-87"})
class PaperCopiesTest {

    private static final int YEAR = 1970;
    private static final List<Person> ONE = List.of(FIRST);
    private static final List<Person> TWO = List.of(FIRST, SECOND);
    private static final Optional<Decision> OPEN = Optional.empty();
    private static final Optional<Decision> SAME = Optional.of(Decision.SAME);
    private static final Optional<Decision> DIFFERENT = Optional.of(Decision.DIFFERENT);

    /** The paper 10 is deleted, and nothing else is a copy of it. */
    @Test
    void theOnlyCopyCountsAgain() {
        assertPapers(build(ONE, copy(11, OPEN).entry()), 0, 0, 11);
        assertPapers(build(ONE, copy(11, SAME).entry()), 0, 0, 11);
    }

    /** Else a checked amount would count twice. The other copies are a question again. */
    @Test
    void ofSeveralCopiesOnlyTheOldestCounts() {
        Paper oldest = copy(13, OPEN).uploadedAt(1);
        Paper second = copy(11, SAME).uploadedAt(2);
        Paper third = copy(12, OPEN).uploadedAt(3);

        assertPapers(build(ONE, second.entry(), third.entry(), oldest.entry()), 2, 0, 13);
        assertPapers(build(ONE, third.entry(), second.entry()), 1, 0, 11);
    }

    /** The parts of one scan have the same time. */
    @Test
    void ofTwoCopiesWithOneTimeTheSmallerIdCounts() {
        assertPapers(build(ONE, copy(12, SAME).entry(), copy(11, SAME).entry()), 1, 0, 11);
        assertPapers(build(ONE, copy(11, SAME).entry(), copy(12, SAME).entry()), 1, 0, 11);
    }

    @Test
    void aPaperThatIsDifferentAlwaysCounts() {
        Paper different = copy(11, DIFFERENT);
        Paper same = copy(12, SAME).uploadedAt(1);

        assertPapers(build(ONE, different.entry(), same.entry()), 0, 0, 11, 12);
    }

    @Test
    void theCopiesOfTwoPapersHaveNothingToDoWithEachOther() {
        Paper other = new Paper(12).duplicateOf(9, SAME);

        assertPapers(build(ONE, copy(11, SAME).entry(), other.entry()), 0, 0, 11, 12);
    }

    /** The question is one of the year of its paper. */
    @Test
    void theOldestCopyCanBeOfAnotherYear() {
        Paper oldest = copy(11, SAME).year(YEAR + 1, ValueState.CHECKED);

        assertPapers(build(ONE, oldest.entry(), copy(12, SAME).entry()), 1, 0);
    }

    /** A virus was found in the first paper later. It is there, but it can never count. */
    @Test
    void aBlockedPaperKeepsNoCopyAway() {
        Paper blocked = new Paper(10).reading(ReadingState.BLOCKED);
        Paper blockedCopy = copy(11, SAME).reading(ReadingState.BLOCKED);

        assertPapers(
                build(ONE, blocked.entry(), blockedCopy.entry(), copy(12, SAME).entry()), 0, 0, 12);
    }

    /** Nobody read the good copy yet. Else the blocked one would win, and nothing would count. */
    @Test
    void aBlockedCopyNeverTakesThePlaceOfAPaperThatIsGone() {
        Paper blocked = copy(11, SAME).reading(ReadingState.BLOCKED);
        Paper stored = copy(12, SAME).reading(ReadingState.STORED).uploadedAt(1);

        assertPapers(build(ONE, blocked.entry(), stored.entry()), 0, 0, 12);
    }

    /** The first paper is there, so the answer of the user counts. */
    @Test
    void aCopyOfACopyStaysAway() {
        Paper second = new Paper(12).duplicateOf(11, SAME);

        assertPapers(build(ONE, copy(11, SAME).entry(), second.entry()), 0, 0, 11);
    }

    /** Its marks lead to the paper behind it, and that one counts. */
    @Test
    void aBlockedCopyDoesNotHideTheFirstPaper() {
        Paper blocked = copy(11, SAME).reading(ReadingState.BLOCKED);
        Paper last = new Paper(12).duplicateOf(11, SAME);

        assertPapers(build(ONE, new Paper(10).entry(), blocked.entry(), last.entry()), 1, 0, 10);
    }

    @Test
    void ofALongChainOnlyOneCounts() {
        Paper second = new Paper(12).duplicateOf(11, SAME).reading(ReadingState.BLOCKED);
        Paper third = new Paper(13).duplicateOf(12, OPEN).reading(ReadingState.BLOCKED);
        Paper last = new Paper(14).duplicateOf(13, SAME);
        CatalogueEntry[] copies = {
            copy(11, SAME).entry(), second.entry(), third.entry(), last.entry()
        };

        assertPapers(build(ONE, copies), 1, 0, 11);
        assertPapers(build(ONE, withFirst(copies)), 1, 0, 10);
    }

    /** No way of the service makes one, but the year must not hang or lose the paper. */
    @Test
    void ofACircleOnePaperCounts() {
        Paper first = new Paper(10).duplicateOf(12, SAME);
        Paper last = new Paper(12).duplicateOf(11, SAME);
        Paper before = new Paper(13).duplicateOf(12, SAME);
        Paper itself = new Paper(14).duplicateOf(14, SAME);

        assertPapers(
                build(
                        ONE,
                        before.entry(),
                        last.entry(),
                        copy(11, SAME).entry(),
                        first.entry(),
                        itself.entry()),
                0,
                0,
                10,
                14);
    }

    /** The second copy of a file is stored and not read, so it has no values. */
    @Test
    void aCopyThatIsReadGoesBeforeAnOlderOne() {
        for (ReadingState state :
                List.of(ReadingState.STORED, ReadingState.SPLIT_REVIEW, ReadingState.FAILED)) {
            Paper older = copy(11, SAME).reading(state);
            Paper read = copy(12, SAME).uploadedAt(1);

            assertPapers(build(ONE, older.entry(), read.entry()), 1, 0, 12);
        }
    }

    @Test
    void ofCopiesThatNobodyReadTheOldestCounts() {
        Paper older = copy(12, SAME).reading(ReadingState.STORED);
        Paper younger = copy(11, SAME).reading(ReadingState.STORED).uploadedAt(1);

        assertPapers(build(ONE, younger.entry(), older.entry()), 1, 0, 12);
    }

    /** A first paper that is there counts, also when only its copy is read. */
    @Test
    void theFirstPaperStaysTheOneThatCounts() {
        Paper first = new Paper(10).reading(ReadingState.STORED).uploadedAt(1);

        assertPapers(build(ONE, first.entry(), copy(11, SAME).entry()), 0, 0, 10);
    }

    /** The copy that counts brings its own person, and the other one is a question. */
    @Test
    void theOldestCopyCanBeOfAnotherPerson() {
        Paper oldest = copy(11, SAME).ofPerson(2);
        YearPapers papers = build(TWO, copy(12, SAME).uploadedAt(1).entry(), oldest.entry());

        assertPapers(papers, 1, 0, 11);
        assertEquals(
                Optional.of(SECOND.personId()), papers.facts().documents().getFirst().personId());
    }

    private static CatalogueEntry[] withFirst(CatalogueEntry... copies) {
        return Stream.concat(Stream.of(new Paper(10).entry()), Stream.of(copies))
                .toArray(CatalogueEntry[]::new);
    }

    private static Paper copy(int number, Optional<Decision> decision) {
        return new Paper(number).duplicateOf(10, decision);
    }
}
