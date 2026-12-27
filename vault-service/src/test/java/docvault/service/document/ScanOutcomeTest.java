package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.job.contract.FailureCode;
import docvault.job.contract.JobType;
import docvault.job.contract.SandboxCodes;
import docvault.service.document.UploadContentV1.MediaType;
import docvault.service.document.UploadContentV1.Page;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadContentV1.Statement;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** The state of an upload after its SCAN (05, sections 3.6 and 5). */
@Covers({"FR-32", "NFR-24"})
class ScanOutcomeTest {

    private static final int MAX_PAGES = 4;
    private static final int MAX_VAULT_PAGES = 10;
    private static final ScanOutcome OUTCOME = new ScanOutcome(MAX_PAGES, MAX_VAULT_PAGES);
    private static final UploadContentV1 NEW =
            upload(ReadingState.READING, MediaType.PDF, Optional.empty(), Optional.empty());

    @Test
    void aGoodResultGivesThePagesAndGoesOn() {
        ScanReport report = new ScanReport(MediaType.PDF, 2, pages(2), true);

        UploadContentV1 after = OUTCOME.ofReport(NEW, report, 0);

        assertEquals(ReadingState.READING, after.readingState());
        assertEquals(Optional.of(2), after.pageCount());
        assertEquals(Optional.of(report.pages()), after.pages());
        assertEquals(Optional.of(Statement.FOUND), after.statement());
        assertEquals(Optional.empty(), after.problem());
        assertSameFile(NEW, after);
    }

    @Test
    void aNewReadingForgetsTheProblemOfTheLastOne() {
        UploadContentV1 again =
                upload(
                        ReadingState.READING,
                        MediaType.PDF,
                        Optional.of(2),
                        Optional.of("sandbox_lost"));

        UploadContentV1 after = OUTCOME.ofReport(again, report(2), 0);

        assertEquals(Optional.empty(), after.problem());
        assertEquals(Optional.empty(), after.statement());
    }

    /** L16 is a number that is still permitted. */
    @Test
    void theVaultMayBeFullToItsLastPage() {
        UploadContentV1 last = OUTCOME.ofReport(NEW, report(2), MAX_VAULT_PAGES - 2);
        UploadContentV1 over = OUTCOME.ofReport(NEW, report(2), MAX_VAULT_PAGES - 1);

        assertEquals(ReadingState.READING, last.readingState());
        assertFailed("vault_full", over);
        assertEquals(Optional.empty(), over.pageCount());
        assertSameFile(NEW, over);
    }

    @ParameterizedTest
    @MethodSource("impossible")
    void aResultThatCannotBeTrueIsRefused(ScanReport report) {
        assertFailed("result_invalid", OUTCOME.ofReport(NEW, report, 0));
    }

    static Stream<ScanReport> impossible() {
        return Stream.of(
                report(0),
                report(MAX_PAGES + 1),
                new ScanReport(MediaType.PDF, 3, pages(2), false),
                new ScanReport(MediaType.PDF, 2, pages(3), false),
                new ScanReport(MediaType.PDF, 2, List.of(page(1), page(1)), false),
                new ScanReport(MediaType.PDF, 2, List.of(page(2), page(1)), false),
                new ScanReport(MediaType.PNG, 1, pages(1), false));
    }

    @Test
    void aPictureHasOnePage() {
        UploadContentV1 picture =
                upload(ReadingState.READING, MediaType.JPEG, Optional.empty(), Optional.empty());

        UploadContentV1 one =
                OUTCOME.ofReport(picture, new ScanReport(MediaType.JPEG, 1, pages(1), false), 0);
        UploadContentV1 two =
                OUTCOME.ofReport(picture, new ScanReport(MediaType.JPEG, 2, pages(2), false), 0);

        assertEquals(ReadingState.READING, one.readingState());
        assertFailed("result_invalid", two);
    }

    /** The original did not change, so another number of pages is a fault. */
    @Test
    void theNumberOfPagesNeverChanges() {
        UploadContentV1 again =
                upload(ReadingState.READING, MediaType.PDF, Optional.of(3), Optional.empty());

        UploadContentV1 after = OUTCOME.ofReport(again, report(2), 0);

        assertFailed("result_invalid", after);
        assertEquals(Optional.of(3), after.pageCount());
    }

    /** Each code that a sandbox may send, and those of the service. Only a virus blocks. */
    @ParameterizedTest
    @EnumSource(FailureCode.class)
    void onlyAVirusBlocksTheUpload(FailureCode code) {
        UploadContentV1 after = ScanOutcome.ofFailure(NEW, code);

        assertEquals(
                code == FailureCode.VIRUS_FOUND ? ReadingState.BLOCKED : ReadingState.FAILED,
                after.readingState());
        assertEquals(Optional.of(code.code()), after.problem());
        assertSameFile(NEW, after);
    }

    @ParameterizedTest
    @EnumSource(value = ReadingState.class, names = "READING", mode = EnumSource.Mode.EXCLUDE)
    void aLateResultChangesNothing(ReadingState state) {
        UploadContentV1 other = upload(state, MediaType.PDF, Optional.empty(), Optional.empty());

        assertThrows(IllegalStateException.class, () -> OUTCOME.ofReport(other, report(1), 0));
        for (FailureCode code : SandboxCodes.permittedFor(JobType.SCAN)) {
            assertThrows(IllegalStateException.class, () -> ScanOutcome.ofFailure(other, code));
        }
    }

    private static void assertFailed(String problem, UploadContentV1 after) {
        assertEquals(ReadingState.FAILED, after.readingState());
        assertEquals(Optional.of(problem), after.problem());
    }

    private static void assertSameFile(UploadContentV1 before, UploadContentV1 after) {
        assertEquals(before.name(), after.name());
        assertEquals(before.mediaType(), after.mediaType());
        assertEquals(before.trueBytes(), after.trueBytes());
        assertEquals(before.sha256(), after.sha256());
        assertEquals(before.objectId(), after.objectId());
        assertEquals(before.jobIds(), after.jobIds());
    }

    private static ScanReport report(int count) {
        return new ScanReport(MediaType.PDF, count, pages(count), false);
    }

    private static List<Page> pages(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(ScanOutcomeTest::page).toList();
    }

    private static Page page(int number) {
        return new Page(number, true, BigDecimal.ONE, BigDecimal.ONE);
    }

    private static UploadContentV1 upload(
            ReadingState state,
            MediaType type,
            Optional<Integer> pageCount,
            Optional<String> problem) {
        return new UploadContentV1(
                "TEST-file",
                type,
                1,
                Optional.of("TEST-hash"),
                Optional.of(new UUID(0, 1)),
                state,
                pageCount,
                pageCount.map(ScanOutcomeTest::pages),
                problem,
                Optional.empty(),
                Optional.empty(),
                List.of(new UUID(0, 2)));
    }
}
