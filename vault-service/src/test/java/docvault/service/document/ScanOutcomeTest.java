package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.job.contract.EndCode;
import docvault.job.contract.FailureCode;
import docvault.job.contract.NormalEnd;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.Page;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadContentV1.Statement;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/** The state of an upload after its SCAN (05, sections 3.6 and 5). */
@Covers({"FR-32", "NFR-24"})
class ScanOutcomeTest {

    private static final int MAX_PAGES = 4;
    private static final int MAX_VAULT_PAGES = 10;
    private static final ScanOutcome OUTCOME =
            new ScanOutcome(new ScanCheck(MAX_PAGES, 100, Duration.ofDays(7)), MAX_VAULT_PAGES);
    private static final UUID JOB = new UUID(0, 2);
    private static final UUID OLD_JOB = new UUID(0, 3);
    private static final Instant START = Instant.EPOCH;
    private static final UploadContentV1 NEW = upload(ReadingState.READING, MediaType.PDF);

    /** An upload that an earlier reading has filled. */
    private static final UploadContentV1 AGAIN =
            new UploadContentV1(
                    "TEST-file",
                    MediaType.PDF,
                    1,
                    Optional.of("TEST-hash"),
                    Optional.of(new UUID(0, 1)),
                    ReadingState.READING,
                    Optional.of(3),
                    Optional.of(pages(3)),
                    Optional.of("sandbox_lost"),
                    Optional.of(List.of(2)),
                    Optional.of(Statement.IMPORTED),
                    List.of(JOB));

    @Test
    void aGoodResultGivesThePagesAndGoesOn() {
        ScanReport report = report(MediaType.PDF, 2, pages(2), true);

        UploadContentV1 after = result(NEW, report, 0);

        assertEquals(ReadingState.READING, after.readingState());
        assertEquals(Optional.of(2), after.pageCount());
        assertEquals(Optional.of(report.pages()), after.pages());
        assertEquals(Optional.of(Statement.FOUND), after.statement());
        assertEquals(Optional.empty(), after.problem());
        assertSameFile(NEW, after);
    }

    @Test
    void aGoodResultForgetsWhatTheLastReadingFound() {
        List<Page> newPages =
                IntStream.rangeClosed(1, 3)
                        .mapToObj(at -> new Page(at, false, BigDecimal.TWO, BigDecimal.ONE))
                        .toList();

        UploadContentV1 after = result(AGAIN, report(MediaType.PDF, 3, newPages, false), 0);

        assertEquals(Optional.of(newPages), after.pages());
        assertEquals(Optional.empty(), after.problem());
        assertEquals(Optional.empty(), after.unreadablePages());
        assertEquals(Optional.empty(), after.statement());
        assertSameFile(AGAIN, after);
    }

    /** L12 and L16 are numbers that are still permitted. */
    @Test
    void theFileAndTheVaultMayBeFullToTheLastPage() {
        UploadContentV1 last = result(NEW, report(MAX_PAGES), MAX_VAULT_PAGES - MAX_PAGES);
        UploadContentV1 over = result(NEW, report(MAX_PAGES), MAX_VAULT_PAGES - MAX_PAGES + 1);

        assertEquals(ReadingState.READING, last.readingState());
        assertEquals(Optional.of(MAX_PAGES), last.pageCount());
        assertFailed("vault_full", over);
        assertEquals(Optional.empty(), over.pageCount());
        assertSameFile(NEW, over);
    }

    @Test
    void aHugeNumberOfPagesIsStillAFullVault() {
        assertFailed("vault_full", result(NEW, report(1), Integer.MAX_VALUE));
        assertFailed("vault_full", result(NEW, report(1), Long.MAX_VALUE));
    }

    /** The person can repair a full vault, but not a result that cannot be true. */
    @Test
    void aBadResultIsBadAlsoInAFullVault() {
        assertFailed("result_invalid", result(NEW, report(MAX_PAGES + 1), MAX_VAULT_PAGES));
    }

    /** The original did not change, so another number of pages is a fault. */
    @ParameterizedTest
    @MethodSource("otherCounts")
    void aRetryCannotChangeTheNumberOfPages(int count) {
        UploadContentV1 after = result(AGAIN, report(count), 0);

        assertFailed("result_invalid", after);
        assertFindingsStay(after);
    }

    static Stream<Integer> otherCounts() {
        return Stream.of(2, 4);
    }

    /** Each code of a failed job, and a cancel by the person. Only a virus blocks. */
    @ParameterizedTest
    @MethodSource("lastEnds")
    void onlyAVirusBlocksTheUpload(EndCode code) {
        UploadContentV1 after = ScanOutcome.ofFailure(AGAIN, JOB, code).orElseThrow();

        assertEquals(
                code == FailureCode.VIRUS_FOUND ? ReadingState.BLOCKED : ReadingState.FAILED,
                after.readingState());
        assertEquals(Optional.of(code.code()), after.problem());
        assertFindingsStay(after);
    }

    @ParameterizedTest
    @EnumSource(
            value = ReadingState.class,
            names = {"STORED", "READING", "SPLIT_REVIEW", "READ", "FAILED"})
    void aVirusOfAnOldJobBlocksTheUploadToo(ReadingState state) {
        UploadContentV1 before = upload(state, MediaType.PDF);

        for (UUID job : List.of(JOB, OLD_JOB)) {
            UploadContentV1 after =
                    ScanOutcome.ofFailure(before, job, FailureCode.VIRUS_FOUND).orElseThrow();
            assertEquals(ReadingState.BLOCKED, after.readingState());
            assertEquals(Optional.of("virus_found"), after.problem());
            assertSameFile(before, after);
        }
    }

    @ParameterizedTest
    @EnumSource(
            value = ReadingState.class,
            names = {"RECEIVING", "BLOCKED"})
    void aVirusChangesNothingWithoutAFileOrWhenItIsBlocked(ReadingState state) {
        UploadContentV1 before = upload(state, MediaType.PDF);

        assertEquals(Optional.empty(), ScanOutcome.ofFailure(before, JOB, FailureCode.VIRUS_FOUND));
    }

    @ParameterizedTest
    @EnumSource(value = ReadingState.class, names = "READING", mode = EnumSource.Mode.EXCLUDE)
    void aLateEndChangesNothing(ReadingState state) {
        assertChangesNothing(upload(state, MediaType.PDF), JOB);
    }

    /** The person tried again, and the first job ends only now. */
    @Test
    void theEndOfAnOldJobChangesNothingInANewReading() {
        assertChangesNothing(NEW, OLD_JOB);
    }

    @Test
    void anEndThatIsNotTheLastOneIsAMistakeOfTheCaller() {
        for (NormalEnd end : List.of(NormalEnd.OK, NormalEnd.VAULT_LOCKED)) {
            assertThrows(
                    IllegalArgumentException.class, () -> ScanOutcome.ofFailure(NEW, JOB, end));
        }
    }

    static Stream<EndCode> lastEnds() {
        return Stream.concat(Stream.of(FailureCode.values()), Stream.of(NormalEnd.CANCELLED));
    }

    private static void assertChangesNothing(UploadContentV1 upload, UUID job) {
        assertEquals(Optional.empty(), OUTCOME.ofReport(upload, job, START, report(1), 0));
        lastEnds()
                .filter(code -> code != FailureCode.VIRUS_FOUND)
                .forEach(code ->
                        assertEquals(Optional.empty(), ScanOutcome.ofFailure(upload, job, code)));
    }

    private static void assertFailed(String problem, UploadContentV1 after) {
        assertEquals(ReadingState.FAILED, after.readingState());
        assertEquals(Optional.of(problem), after.problem());
    }

    private static void assertFindingsStay(UploadContentV1 after) {
        assertEquals(AGAIN.pageCount(), after.pageCount());
        assertEquals(AGAIN.pages(), after.pages());
        assertEquals(AGAIN.unreadablePages(), after.unreadablePages());
        assertEquals(AGAIN.statement(), after.statement());
        assertSameFile(AGAIN, after);
    }

    private static void assertSameFile(UploadContentV1 before, UploadContentV1 after) {
        assertEquals(before.name(), after.name());
        assertEquals(before.mediaType(), after.mediaType());
        assertEquals(before.trueBytes(), after.trueBytes());
        assertEquals(before.sha256(), after.sha256());
        assertEquals(before.objectId(), after.objectId());
        assertEquals(before.jobIds(), after.jobIds());
    }

    private static UploadContentV1 result(
            UploadContentV1 upload, ScanReport report, long otherPages) {
        return OUTCOME.ofReport(upload, JOB, START, report, otherPages).orElseThrow();
    }

    private static ScanReport report(int count) {
        return report(MediaType.PDF, count, pages(count), false);
    }

    private static ScanReport report(
            MediaType type, int count, List<Page> pages, boolean statementFound) {
        return new ScanReport(type, count, pages, statementFound, START.toString());
    }

    private static List<Page> pages(int count) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(at -> new Page(at, true, BigDecimal.ONE, BigDecimal.ONE))
                .toList();
    }

    private static UploadContentV1 upload(ReadingState state, MediaType type) {
        return new UploadContentV1(
                "TEST-file",
                type,
                1,
                Optional.of("TEST-hash"),
                Optional.of(new UUID(0, 1)),
                state,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(JOB));
    }
}
