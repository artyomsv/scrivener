package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.AccessEvent;
import docvault.service.accesslog.LockReason;
import docvault.service.accesslog.dao.AccessLogDao;
import docvault.service.db.PoolSettings;
import docvault.service.deletion.AccountRound;
import docvault.service.document.DocumentRows.Ids;
import docvault.service.document.ExportedRows;
import docvault.service.document.ListedPapers;
import docvault.service.document.UploadRows;
import docvault.service.ops.Features;
import docvault.service.ops.TestCertificate;
import docvault.service.ops.TestFlag;
import docvault.service.vault.TestUnlock;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-DOC-21 and T-ISO-02: the own access log in part 1 (docs/spec/05, section 18.2). */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-06", "FR-09", "FR-90", "NFR-14"})
class ExportLogFileTest extends PartWork {

    private static final String LOG = "data/access-log.csv";

    /** Their names together are larger than all buffers between the service and the browser. */
    private static final int MANY = 400;

    private static final int LONG_NAME = 100_000;

    @Inject AccountRound round;

    private void add(String user, AccessEvent... events) {
        users.asUser(
                user,
                tx -> {
                    Arrays.stream(events).forEach(event -> new AccessLogDao().add(tx, event));
                    return true;
                });
    }

    @Test
    void theLogHasOnlyTheOwnLines() throws Exception {
        String other = users.add();
        TestUnlock.openNew(users, other);
        UUID foreign = UUID.randomUUID();
        UUID own = UUID.randomUUID();
        add(other, AccessEvent.of(AccessAction.DOCUMENT_OPENED, foreign));
        add(sub, AccessEvent.of(AccessAction.DOCUMENT_OPENED, own));
        add(other, AccessEvent.of(AccessAction.DOCUMENT_DELETED, foreign));

        String log = loaded(planned()).text(LOG);

        assertFalse(log.contains(foreign.toString()), log);
        List<Map<String, String>> rows = CsvRows.of(log);
        assertEquals(own.toString(), rows.getFirst().get("record"));
        assertEquals(
                users.asUser(sub, tx -> new AccessLogDao().before(tx, Long.MAX_VALUE, 1_000))
                        .size(),
                rows.size());
    }

    /** More than the service reads at a time. */
    @Test
    void eachLineIsThereOnceAndTheNewestIsTheFirst() throws Exception {
        AccessEvent[] events = new AccessEvent[2 * FirstFiles.LINES + 1];
        Arrays.setAll(events, _ -> AccessEvent.of(AccessAction.DOCUMENT_OPENED, UUID.randomUUID()));
        add(sub, events);

        List<Map<String, String>> rows = CsvRows.of(loaded(planned()).text(LOG));

        List<String> expected =
                Arrays.stream(events)
                        .map(event -> event.recordId().orElseThrow().toString())
                        .toList()
                        .reversed();
        assertEquals(
                expected,
                rows.subList(0, events.length).stream().map(row -> row.get("record")).toList());
        assertTrue(rows.size() > events.length, "the lines before, for example of the unlock");
    }

    @Test
    void aLineSaysInWordsWhatHappened() throws Exception {
        UUID session = UUID.randomUUID();
        add(
                sub,
                new AccessEvent(
                        AccessAction.VAULT_LOCKED,
                        Optional.of(LockReason.IDLE),
                        Optional.empty(),
                        Optional.of(session)));

        Map<String, String> row = CsvRows.of(loaded(planned()).text(LOG)).getFirst();

        assertTrue(row.remove("time_utc").endsWith("Z"));
        assertEquals(
                Map.of(
                        "action", "VAULT_LOCKED",
                        "reason", "IDLE",
                        "text_de", "Tresor gesperrt: längere Zeit nichts getan",
                        "text_en", "Vault locked: nothing done for some time",
                        "record", "",
                        "session", session.toString()),
                row);
    }

    /** The log is read after the lock, because it needs only the login. */
    @Test
    void aLockDuringTheTablesLetsThePartEnd() throws Exception {
        Ids ids = small();
        UUID export = planned(ids);
        manyDocuments(ids);
        try (PartDownload part = waiting(export)) {
            new ExportCall(browser).lock("ALL");

            TestZip zip = TestZip.of(part.rest());

            assertEquals(
                    List.of("originals/00001_TEST-letter.pdf", "SHA256SUMS"),
                    zip.namesAfterTheTables());
            assertArrayEquals(
                    UploadRows.CONTENT.getBytes(StandardCharsets.US_ASCII),
                    zip.bytes("originals/00001_TEST-letter.pdf"));
            assertEquals("VAULT_LOCKED", CsvRows.of(zip.text(LOG)).getFirst().get("action"));
            zip.assertSums();
        }
        assertNothingIsLeft();
    }

    /** Nobody finds the own lines any more. An empty log would look like a whole one. */
    @Test
    void theDeletionOfTheAccountBeforeTheLogCutsThePart() throws Exception {
        Ids ids = small();
        UUID export = planned(ids);
        manyDocuments(ids);
        try (TestFlag _ = TestFlag.on(Features.ACCOUNT_DELETION);
                PartDownload part = waiting(export)) {
            new ExportCall(browser).deleteTheAccount();
            round.run(sub);

            assertThrows(IOException.class, part::rest);
        }
        assertNothingIsLeft();
    }

    private static void manyDocuments(Ids ids) {
        QuarkusMock.installMockForType(
                ExportedRows.many(ids.upload(), MANY, LONG_NAME), ListedPapers.class);
    }
}
