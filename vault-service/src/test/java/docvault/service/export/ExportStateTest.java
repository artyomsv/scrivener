package docvault.service.export;

import static docvault.service.export.ExportCall.assertRefused;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.TestUnlock;
import docvault.service.web.TestClock;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * T-DOC-20, GET /api/exports/{exportId}: what a page asks before the browser loads a part
 * (docs/spec/03, section 11). It answers as the part would, and starts nothing.
 */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-09", "FR-06"})
class ExportStateTest extends PartWork {

    @Inject TestClock clock;

    private HttpResponse<String> state(TestBrowser of, UUID export)
            throws IOException, InterruptedException {
        return of.get(ExportCall.PATH + "/" + export);
    }

    private void assertRunning(boolean isRunning, UUID export) throws Exception {
        HttpResponse<String> answer = state(browser, export);
        assertEquals(200, answer.statusCode(), answer::body);
        assertEquals(new JsonObject().put("partRunning", isRunning), new JsonObject(answer.body()));
    }

    @Test
    void itSaysIfAPartIsOnItsWay() throws Exception {
        UUID export = planned(large(LARGE));
        assertRunning(false, export);

        try (PartDownload part = waiting(export)) {
            assertRunning(true, export);
            part.rest();
        }

        assertNothingIsLeft();
        assertRunning(false, export);
    }

    @Test
    void itStartsNothingAndWritesNoLine() throws Exception {
        UUID export = planned(small());

        for (int i = 0; i < 3; i++) {
            assertRunning(false, export);
        }

        assertEquals(0, keys.all());
        assertEquals(0, files.opened());
        assertFalse(streams.isRunning(sub));
        assertEquals(List.of(), ExportRows.lines(users, sub));
    }

    /** T-ISO-01. The answers for a foreign and for an unknown export are the same. */
    @Test
    void onlyThePersonOfThePlanGetsAnAnswer() throws Exception {
        UUID export = planned(small());
        TestBrowser other = TestUnlock.openNew(users, users.add());

        assertRefused(404, "not_found", state(other, export));
        assertRefused(404, "not_found", state(browser, UUID.randomUUID()));
        assertRunning(false, export);
    }

    @Test
    void aNewPlanEndsTheOlderOne() throws Exception {
        UUID older = planned(small());

        UUID newer = planned(small());

        assertRefused(404, "not_found", state(browser, older));
        assertRunning(false, newer);
    }

    @Test
    void afterFourHoursThePlanIsGone() throws Exception {
        UUID export = planned(small());

        clock.skip(Duration.ofHours(4));

        // The vault has ended too, so the person unlocks again.
        assertRefused(404, "not_found", state(TestUnlock.openAgain(sub), export));
    }

    @Test
    void aLockedVaultGivesNoAnswer() throws Exception {
        UUID export = planned(small());
        new ExportCall(browser).lock("THIS");

        assertRefused(423, "vault_locked", state(browser, export));
    }

    @Test
    void withoutTheFlagThereIsNoAnswer() throws Exception {
        UUID export = planned(small());
        flag.close();

        assertRefused(404, "not_found", state(browser, export));
    }
}
