package docvault.service.document;

import static docvault.service.document.TestPapers.id;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.DocumentContentV1.Duplicate;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.DocumentContentV1.Duplicate.Kind;
import docvault.service.document.MarkMoves.Paper;
import docvault.service.document.MarkMoves.Rank;
import docvault.service.document.PaperCopies.Part;
import docvault.service.search.CatalogueEntry;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The marks of the copies when papers go (docs/spec/05, section 11.3). */
@Covers({"FR-10", "FR-26", "FR-27"})
class MarkMovesTest {

    private static final Optional<Decision> OPEN = Optional.empty();
    private static final Optional<Decision> SAME = Optional.of(Decision.SAME);
    private static final Optional<Decision> DIFFERENT = Optional.of(Decision.DIFFERENT);

    /** By the number of the paper. Each one has an upload of its own. */
    private final Map<UploadId, Rank> ranks = new HashMap<>();

    @Test
    void theOldestCopyTakesThePlace() {
        List<Paper> papers =
                List.of(paper(1), copy(2, 1, SAME), copy(3, 1, SAME), copy(4, 1, OPEN));
        rank(2, true, 20);
        rank(3, true, 10);
        rank(4, true, 30);

        assertEquals(List.of("2 -> 3", "3", "4 -> 3"), moves(papers, 1));
    }

    /**
     * The facts take the same copy while the first paper is only gone. So the move changes no sum:
     * one copy counts, and the others are a question to the user again.
     */
    @Test
    void theCopyThatTheFactsTookCountsAndTheOthersAreAQuestion() {
        List<Paper> copies = List.of(copy(2, 1, SAME), copy(3, 1, SAME), copy(4, 1, OPEN));
        List<Paper> papers = Stream.concat(Stream.of(paper(1)), copies.stream()).toList();
        rank(2, true, 20);
        rank(3, true, 10);
        rank(4, true, 30);
        Map<DocumentId, Optional<Duplicate>> moves = marks(papers, 1).moves(ranks);

        List<CatalogueEntry> before = copies.stream().map(one -> entry(one, one.mark())).toList();
        List<CatalogueEntry> after =
                copies.stream().map(one -> entry(one, moves.get(one.id()))).toList();

        List<Part> wanted = List.of(Part.OPEN, Part.COUNTS, Part.OPEN);
        assertEquals(wanted, partsOf(before));
        assertEquals(wanted, partsOf(after));
    }

    /** A copy that nobody read has no values, so the amount would be missing. */
    @Test
    void aCopyThatIsReadGoesBeforeAnOlderOne() {
        List<Paper> papers = List.of(paper(1), copy(2, 1, OPEN), copy(3, 1, SAME));
        rank(2, false, 10);
        rank(3, true, 20);

        assertEquals(List.of("2 -> 3", "3"), moves(papers, 1));
    }

    /** PostgreSQL compares IDs without a sign. UUID.compareTo would take the other one. */
    @Test
    void ofTwoEqualCopiesTheSmallerIdTakesThePlace() {
        UUID low = UUID.fromString("7fffffff-0000-4000-8000-000000000000");
        UUID high = UUID.fromString("80000000-0000-4000-8000-000000000000");
        List<Paper> papers = List.of(paper(1), copy(high, id(1), SAME), copy(low, id(1), SAME));
        rank(low, true, 10);
        rank(high, true, 10);

        MarkMoves marks = new MarkMoves(papers, Set.of(new DocumentId(id(1))));
        Map<DocumentId, Optional<Duplicate>> moves = marks.moves(ranks);

        assertEquals(Optional.empty(), moves.get(new DocumentId(low)));
        assertEquals(
                Optional.of(new Duplicate(Kind.SAME_PAPER, low, OPEN, Optional.empty())),
                moves.get(new DocumentId(high)));
    }

    @Test
    void aBlockedCopyNeverTakesThePlace() {
        List<Paper> papers = List.of(paper(1), copy(2, 1, SAME), copy(3, 1, SAME));
        rank(3, false, 20);

        assertEquals(List.of("2 -> 3", "3"), moves(papers, 1));
    }

    /** The facts look through the mark, and take a copy as soon as it can count. */
    @Test
    void whenNoCopyCanCountTheirMarksStay() {
        List<Paper> papers = List.of(paper(1), copy(2, 1, SAME), copy(3, 1, OPEN));

        assertEquals(List.of(), moves(papers, 1));
    }

    /** Only here somebody can still see it. Later the mark of the paper is gone. */
    @Test
    void theCopiesOfACopyNameItsFirstPaper() {
        List<Paper> papers = List.of(paper(1), copy(2, 1, SAME), copy(3, 2, SAME));

        assertEquals(List.of("3 -> 1"), moves(papers, 2));
        assertEquals(Set.of(), marks(papers, 2).uploads());
    }

    /** The paper was another one than its mark says, so its copies are a group of their own. */
    @Test
    void theCopiesOfAnotherPaperDoNotFollowItsMark() {
        List<Paper> papers = List.of(paper(1), copy(2, 1, DIFFERENT), copy(3, 2, SAME));
        rank(3, true, 10);

        assertEquals(List.of("3"), moves(papers, 2));
    }

    @Test
    void theAnswerAnotherPaperGoesAwayWithThePaper() {
        List<Paper> papers =
                List.of(paper(1), copy(2, 1, DIFFERENT), copy(3, 2, SAME), copy(4, 1, SAME));
        rank(4, true, 10);

        assertEquals(List.of("2", "4"), moves(papers, 1));
    }

    /** An upload takes all its documents along, and two of them can be of one group. */
    @Test
    void aPaperThatGoesTooNeverTakesThePlace() {
        List<Paper> papers =
                List.of(paper(1), copy(2, 1, SAME), copy(3, 1, SAME), copy(4, 2, OPEN));
        rank(2, true, 10);
        rank(3, true, 20);
        rank(4, true, 30);

        assertEquals(List.of("3", "4 -> 3"), moves(papers, 1, 2));
        assertEquals(List.of(), moves(papers, 1, 2, 3, 4));
    }

    /** No way of the service makes one. */
    @Test
    void aCircleEndsWithOneFirstPaper() {
        List<Paper> papers =
                List.of(copy(1, 2, SAME), copy(2, 1, SAME), copy(3, 1, SAME), copy(4, 2, SAME));
        rank(3, true, 10);
        rank(4, true, 20);

        assertEquals(List.of("3", "4 -> 3"), moves(papers, 1, 2));

        rank(2, true, 5);
        assertEquals(List.of("2", "3 -> 2"), moves(papers, 1));
    }

    @Test
    void aMarkThatNamesAMissingPaperCountsAsNone() {
        List<Paper> papers = List.of(copy(1, 9, SAME), copy(2, 1, SAME));
        rank(2, true, 10);

        assertEquals(List.of("2"), moves(papers, 1));
    }

    @Test
    void theOtherGroupsKeepTheirMarks() {
        List<Paper> papers =
                List.of(paper(1), copy(2, 1, SAME), paper(3), copy(4, 3, SAME), copy(5, 3, OPEN));

        assertEquals(List.of(), moves(papers, 5));
        assertEquals(List.of(), moves(papers, 2));
    }

    private static Paper paper(int number) {
        return new Paper(
                new DocumentId(id(number)), new UploadId(id(number + 100)), Optional.empty());
    }

    private static Paper copy(int number, int first, Optional<Decision> decision) {
        return new Paper(
                new DocumentId(id(number)),
                new UploadId(id(number + 100)),
                mark(id(first), decision));
    }

    /** The upload has the ID of the document. */
    private static Paper copy(UUID document, UUID first, Optional<Decision> decision) {
        return new Paper(new DocumentId(document), new UploadId(document), mark(first, decision));
    }

    private static Optional<Duplicate> mark(UUID first, Optional<Decision> decision) {
        return Optional.of(
                new Duplicate(
                        Kind.SAME_PAPER, first, decision, decision.map(known -> Instant.EPOCH)));
    }

    /** What the facts see of this paper: its mark, and the time of its upload. */
    private CatalogueEntry entry(Paper paper, Optional<Duplicate> mark) {
        int number = numberOf(paper.id().value());
        long second = ranks.get(paper.upload()).uploadedAt().getEpochSecond();
        TestPapers.Paper entry = new TestPapers.Paper(number).uploadedAt(second);
        if (mark.isEmpty()) {
            return entry.entry();
        }
        Optional<CatalogueEntry.Duplicate.Decision> answer =
                mark.get().decision().map(MarkMovesTest::inTheFacts);
        return entry.duplicateOf(numberOf(mark.get().otherDocumentId()), answer).entry();
    }

    private static CatalogueEntry.Duplicate.Decision inTheFacts(Decision answer) {
        return CatalogueEntry.Duplicate.Decision.valueOf(answer.name());
    }

    private static int numberOf(UUID id) {
        return (int) (id.getLeastSignificantBits() & 0xff);
    }

    private static List<Part> partsOf(List<CatalogueEntry> papers) {
        PaperCopies copies = new PaperCopies(papers);
        return papers.stream().map(copies::of).toList();
    }

    private void rank(int number, boolean isRead, long second) {
        rank(id(number + 100), isRead, second);
    }

    private void rank(UUID upload, boolean isRead, long second) {
        ranks.put(new UploadId(upload), new Rank(isRead, Instant.ofEpochSecond(second)));
    }

    private static MarkMoves marks(List<Paper> papers, int... gone) {
        return new MarkMoves(
                papers,
                Arrays.stream(gone)
                        .mapToObj(number -> new DocumentId(id(number)))
                        .collect(Collectors.toSet()));
    }

    /** Each change as "document" for no mark any more, or "document -> first paper". */
    private List<String> moves(List<Paper> papers, int... gone) {
        return marks(papers, gone).moves(ranks).entrySet().stream()
                .map(move ->
                        Stream.concat(
                                        Stream.of(move.getKey().value()),
                                        move.getValue().map(MarkMovesTest::named).stream())
                                .map(known ->
                                        Long.toString(known.getLeastSignificantBits() & 0xff, 16))
                                .collect(Collectors.joining(" -> ")))
                .toList();
    }

    /** A mark that moved has no decision: the answer was about the paper that is gone. */
    private static UUID named(Duplicate mark) {
        assertEquals(OPEN, mark.decision());
        assertEquals(Optional.empty(), mark.decidedAt());
        return mark.otherDocumentId();
    }
}
