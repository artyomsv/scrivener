package docvault.service.export;

import static docvault.service.export.ExportCall.assertRefused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.PoolSettings;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.Originals;
import docvault.service.document.UploadRows;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-DOC-20: what one part of an export gives, and to whom (docs/spec/05, section 18). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-09", "NFR-14"})
class ExportPartTest extends PartWork {

    private static final int SIZE = 2_500_000;

    @Test
    void thePartHasEachOriginalWithItsNumberAndItsHash() throws Exception {
        UUID export = planned(large(SIZE), small(), small());

        TestZip zip = loaded(export);

        assertEquals(
                List.of(FIRST, SECOND, "originals/00003_TEST-letter.pdf", "SHA256SUMS"),
                zip.names());
        assertArrayEquals(Originals.original(SIZE), zip.bytes(FIRST));
        assertEquals(UploadRows.CONTENT, zip.text(SECOND));
        zip.assertSums();
        assertEquals(3, keys.all());
        assertNothingIsLeft();
    }

    /** A real export and its first part, as the page does it. */
    @Test
    void aPlanOfTheServiceCanBeLoaded() throws Exception {
        small();

        ExportId export = ExportCall.idOf(new ExportCall(browser).started());

        TestZip zip = loaded(export.value());
        assertEquals(List.of("originals/00001_TEST-letter.pdf", "SHA256SUMS"), zip.names());
        zip.assertSums();
    }

    /** The headers name nothing of the person, and no size that nobody knows. */
    @Test
    void theHeadersSayOnlyTheNumberOfThePart() throws Exception {
        UUID export = TestExports.add(plans, sub, List.of(small().upload(), small().upload()), 1);

        HttpResponse<byte[]> answer = browser.download(TestExports.pathOf(export, 2));

        HttpHeaders headers = answer.headers();
        assertEquals("application/zip", headers.firstValue("Content-Type").orElseThrow());
        assertEquals(
                "attachment; filename=\"export-2.zip\"",
                headers.firstValue("Content-Disposition").orElseThrow());
        assertEquals("no-store", headers.firstValue("Cache-Control").orElseThrow());
        assertEquals("none", headers.firstValue("Accept-Ranges").orElseThrow());
        assertFalse(headers.firstValue("Content-Length").isPresent());
        assertEquals(List.of(SECOND, "SHA256SUMS"), TestZip.of(answer.body()).names());
    }

    /** Each part can be loaded again. */
    @Test
    void anEmptyPartIsAGoodZip() throws Exception {
        UUID export = planned();

        for (int i = 0; i < 2; i++) {
            TestZip zip = loaded(export);
            assertEquals(List.of("SHA256SUMS"), zip.names());
            assertEquals("", zip.text("SHA256SUMS"));
        }
    }

    /** T-ISO-01. The answers for a foreign and for an unknown export are the same. */
    @Test
    void onlyThePersonOfThePlanGetsAPart() throws Exception {
        UUID export = planned(small());
        TestBrowser other = TestUnlock.openNew(users, users.add());

        assertRefused(404, "not_found", other.get(TestExports.pathOf(export, 1)));
        assertRefused(404, "not_found", asked(UUID.randomUUID(), 1));
        for (int part : List.of(-1, 0, 2)) {
            assertRefused(404, "not_found", asked(export, part));
        }
        String noNumber = TestExports.pathOf(export, 1) + "x";
        assertEquals(404, browser.get(noNumber).statusCode());
        assertEquals(0, keys.all());

        assertEquals(200, asked(export, 1).statusCode());
    }

    @Test
    void withoutTheFlagThereIsNoPart() throws Exception {
        UUID export = planned(small());
        flag.close();

        assertRefused(404, "not_found", asked(export, 1));
    }

    @Test
    void aLockedVaultGivesNoPart() throws Exception {
        UUID export = planned(small());
        new ExportCall(browser).lock("THIS");

        assertRefused(423, "vault_locked", asked(export, 1));
        assertEquals(0, keys.all());
    }

    @Test
    void noLogHoldsANameOrAnId() throws Exception {
        Ids first = large(SIZE);
        Ids second = small();
        UUID export = planned(first, second);
        // So the log also has the lines for a file that is not given.
        Originals.change(storage.memory, users, sub, second, 20);
        List<TestZip> zips = new ArrayList<>();

        List<JsonObject> log =
                LogLines.ofRequests(() -> {
                    try {
                        zips.add(loaded(export));
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });

        assertEquals(List.of(FIRST, "missing.csv", "SHA256SUMS"), zips.getFirst().names());
        assertTrue(log.toString().contains("/api/exports/{exportId}/parts/{part}"), log::toString);
        List<String> secrets =
                List.of(
                        Originals.NAME,
                        "TEST-letter",
                        sub,
                        export.toString(),
                        first.upload().toString(),
                        second.upload().toString());
        for (String secret : secrets) {
            assertFalse(log.toString().contains(secret), log::toString);
        }
    }
}
