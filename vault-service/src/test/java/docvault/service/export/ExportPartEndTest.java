package docvault.service.export;

import static docvault.service.export.ExportCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.Originals;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.storage.StoreFault;
import docvault.service.storage.WatchedFiles;
import docvault.service.vault.CheckPurpose;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-20: one part for each user, and how it ends. Each end gives the place back, closes the file
 * of S3 and overwrites the data keys (docs/spec/05, section 18.1).
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-09", "NFR-24"})
class ExportPartEndTest extends PartWork {

    private static final int SIZE = 2_500_000;

    /** In the third locked part of 1 MiB, so the first bytes are at the browser. */
    private static final int LATE = 2_200_000;

    private static final String ONE_DAMAGED =
            "\"number\";\"name\";\"reason\"\r\n1;\""
                    + Originals.NAME
                    + ".pdf\";\"file_damaged\"\r\n";

    @Test
    void theSecondPartOfOneUserWaitsAndOtherWorkGoesOn() throws Exception {
        Ids other = small();
        UUID export = planned(large(LARGE), other);
        TestBrowser browserOfB = TestUnlock.openNew(users, users.add());

        try (PartDownload part = waiting(export)) {
            HttpResponse<String> second = asked(export, 1);
            assertRefused(429, "too_many_requests", second);
            assertEquals("30", second.headers().firstValue("Retry-After").orElseThrow());
            assertEquals(200, browser.download(Originals.pathOf(other.document())).statusCode());
            assertEquals(201, statusOfAnExport(browserOfB));

            assertEquals(2, TestZip.of(part.rest()).names().size() - 1);
        }

        assertNothingIsLeft();
        assertEquals(200, asked(export, 1).statusCode());
    }

    private static int statusOfAnExport(TestBrowser browser) throws Exception {
        ExportCall call = new ExportCall(browser);
        return call.start(call.passed(CheckPurpose.EXPORT)).statusCode();
    }

    /** Its plan would take the place of the one that the person loads. */
    @Test
    void aNewExportWaitsForTheEndOfThePartAndKeepsItsCheck() throws Exception {
        UUID export = planned(large(LARGE));
        ExportCall call = new ExportCall(browser);
        String check = call.passed(CheckPurpose.EXPORT);

        try (PartDownload part = waiting(export)) {
            assertRefused(409, "state_conflict", call.start(check));
            assertEquals(List.of("EXPORT PASSED"), ExportRows.checks(users, sub));
            part.rest();
        }

        assertNothingIsLeft();
        assertEquals(201, call.start(check).statusCode());
    }

    @Test
    void aBrowserThatGoesAwayGivesThePlaceBack() throws Exception {
        UUID export = planned(large(LARGE), small());

        try (PartDownload part = waiting(export)) {
            assertEquals(200, part.answer().statusCode());
            assertEquals(1, files.open());
            assertEquals(2, keys.usable(), "the part has its keys");
        }

        assertNothingIsLeft();
        assertEquals(200, asked(export, 1).statusCode());
    }

    /** S3 goes away after the first bytes. This is no changed file, so the next try has it. */
    @Test
    void aFaultOfTheStorageInTheMiddleCutsWithoutAnAlarm() throws Exception {
        Ids first = large(SIZE);
        UUID export = planned(first, small());
        storage.memory.reading = content -> files.watch(WatchedFiles.brokenAfter(content, LATE));

        List<JsonObject> log = logOfACut(export);

        assertEquals(0, Originals.alarmsIn(log), log::toString);
        assertEquals("0", Originals.alarmsOf(users, sub, first.upload()));
        assertNothingIsLeft();
        storage.memory.reading = files::watch;
        assertEquals(List.of(FIRST, SECOND, "SHA256SUMS"), loaded(export).names());
    }

    /** The first try is cut, because the file is in the ZIP already. The next one names it. */
    @Test
    void aChangeInTheMiddleCutsOnceAndIsNamedThen() throws Exception {
        Ids first = large(SIZE);
        UUID export = planned(first, small());
        Originals.change(storage.memory, users, sub, first, LATE);

        assertCutOnceAndNamedThen(export, first);
    }

    /** Only the end of a file shows that a byte is missing there. */
    @Test
    void aShorterFileCutsOnceAndIsNamedThen() throws Exception {
        Ids first = large(SIZE);
        UUID export = planned(first, small());
        Originals.resize(storage.memory, users, sub, first, -1);

        assertCutOnceAndNamedThen(export, first);
    }

    private void assertCutOnceAndNamedThen(UUID export, Ids first) throws Exception {
        List<JsonObject> log = logOfACut(export);

        assertEquals(1, Originals.alarmsIn(log), log::toString);
        // The line with the cause of the cut is there, and it has no name of a file.
        assertTrue(log.toString().contains("\"request_failed\""), log::toString);
        assertNamesNothing(log, export, first);
        assertEquals("1", Originals.alarmsOf(users, sub, first.upload()));
        assertNothingIsLeft();
        TestZip zip = loaded(export);
        assertEquals(List.of(SECOND, "missing.csv", "SHA256SUMS"), zip.names());
        assertEquals(ONE_DAMAGED, zip.text("missing.csv"));
        zip.assertSums();
    }

    @Test
    void aChangeAtTheStartLeavesOnlyThisFileOut() throws Exception {
        Ids first = large(SIZE);
        UUID export = planned(first, small());
        Originals.change(storage.memory, users, sub, first, 100);

        TestZip zip = loaded(export);

        assertEquals(List.of(SECOND, "missing.csv", "SHA256SUMS"), zip.names());
        assertEquals(ONE_DAMAGED, zip.text("missing.csv"));
        assertEquals("1", Originals.alarmsOf(users, sub, first.upload()));
        assertNothingIsLeft();
    }

    /** Before the first byte, a fault has its usual code. */
    @Test
    void aStorageThatDoesNotAnswerIsARefusal() throws Exception {
        UUID export = planned(small());
        storage.memory.fault = Optional.of(StoreFault.UNREACHABLE);

        assertRefused(503, "service_unavailable", asked(export, 1));

        storage.memory.fault = Optional.empty();
        assertNothingIsLeft();
        assertArrayEquals(
                new String[] {"originals/00001_TEST-letter.pdf", "SHA256SUMS"},
                loaded(export).names().toArray());
    }

    /** The cut also ends the connection of this browser, so another one sends the last request. */
    private List<JsonObject> logOfACut(UUID export) throws Exception {
        TestBrowser other = TestUnlock.openNew(users, users.add());
        return LogLines.ofRequests(() -> {
            assertThrows(IOException.class, () -> browser.download(TestExports.pathOf(export, 1)));
            try {
                // The log waits for a request with an answer.
                assertRefused(
                        404, "not_found", other.get(TestExports.pathOf(UUID.randomUUID(), 1)));
            } catch (IOException | InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
