package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Binder;
import docvault.service.document.TestUploads;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import docvault.service.storage.StoreFault;
import io.vertx.core.json.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * A deletion from its task to the delete list (docs/spec/02, section 14.1). The numbers are the
 * uploads, documents, data keys, files and marked files that the user still has.
 */
@Covers({"FR-10", "NFR-54", "NFR-55"})
class DeletionStepsTest {

    private static final String LISTED = "LISTED DONE";
    private static final String NOTHING = "0 0 0 0 0";

    private static final String OLDER =
            "UPDATE vault.stored_object SET delete_after = now() + interval '35 days'";

    private final TestDeletions test = new TestDeletions();
    private final String user = test.users.add();

    @AfterEach
    void close() {
        test.close();
    }

    @Test
    void anUploadLeavesNothing() {
        Rows gone = test.upload(user, 2);
        Rows stays = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, gone.upload().value());

        test.run().round();

        assertEquals("1 1 4 1 0", test.counts(user));
        assertEquals(Set.of(stays.name()), test.store.files.keySet());
        assertEquals(List.of(LISTED), test.states(user));
    }

    /** The other document needs the file. */
    @Test
    void aDocumentLeavesTheFileForTheOthers() {
        Rows upload = test.upload(user, 2);
        test.plan(user, DeletionTarget.DOCUMENT, upload.documents().getFirst().value());
        test.run().round();
        assertEquals("1 1 4 1 0", test.counts(user));
        assertEquals(1, test.store.files.size());

        test.plan(user, DeletionTarget.DOCUMENT, upload.documents().getLast().value());
        test.run().round();
        assertEquals(NOTHING, test.counts(user));
        assertTrue(test.store.files.isEmpty());
        assertEquals(2, test.list.entries.size());
    }

    /**
     * A backup from before a split has the upload with another document. Without its own entry the
     * upload would come back with a restore.
     */
    @Test
    void anUploadThatGoesWithItsLastDocumentHasItsOwnEntry() {
        Rows upload = test.upload(user, 1);
        String document = upload.documents().getFirst().value().toString();
        test.plan(user, DeletionTarget.DOCUMENT, upload.documents().getFirst().value());

        // The first round adds the task of the upload, and the second one ends it.
        test.run().round();
        test.run().round();

        assertEquals(List.of(LISTED, LISTED), test.states(user));
        assertEquals(
                Set.of("DOCUMENT " + document, "UPLOAD " + upload.upload().value()),
                test.list.entries.values().stream()
                        .map(JsonObject::new)
                        .map(DeletionStepsTest::target)
                        .collect(Collectors.toSet()));
    }

    @Test
    void theEntryHoldsOnlyIdsTheTypeAndTheTime() {
        Rows upload = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        Instant before = databaseTime();

        test.run().round();

        JsonObject entry = new JsonObject(test.list.entries.values().iterator().next());
        assertEquals(Set.of("vaultId", "targetType", "targetId", "at"), entry.fieldNames());
        assertEquals(test.users.load(user).id().value().toString(), entry.getString("vaultId"));
        assertEquals("UPLOAD", entry.getString("targetType"));
        assertEquals(upload.upload().value().toString(), entry.getString("targetId"));
        // Not rounded: a backup of the same second can still have the rows.
        assertTrue(Instant.parse(entry.getString("at")).isAfter(before));
        assertFalse(entry.encode().contains(user));
    }

    /** What the user asks for: the rows go at once, and a planned deletion ends. */
    @Test
    void aDeletionOfTheUserGoesOnAfterItsRows() {
        Rows upload = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        test.users.with(
                user,
                (tx, vault) -> {
                    test.rows.delete(tx, vault, upload.upload());
                    test.deletions.rowsGo(
                            tx, vault, DeletionTarget.UPLOAD, upload.upload().value());
                    return "";
                });
        assertEquals("0 0 0 1 1", test.counts(user));

        test.run().round();

        assertEquals(NOTHING, test.counts(user));
        assertEquals(1, test.list.entries.size());
        assertEquals(Set.of("NEW CANCELLED", LISTED), Set.copyOf(test.states(user)));
    }

    @Test
    void nothingGoesWithoutADueTask() {
        Rows upload = test.upload(user, 1);
        String all = test.counts(user);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value(), Duration.ofHours(1));
        test.run().round();
        assertEquals(all, test.counts(user));

        test.cancel(user, DeletionTarget.UPLOAD, upload.upload().value());
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        assertTrue(test.cancel(user, DeletionTarget.UPLOAD, upload.upload().value()));
        // The ID of an upload is no document.
        test.plan(user, DeletionTarget.DOCUMENT, upload.upload().value());
        test.plan(user, DeletionTarget.PERIOD, upload.upload().value());
        test.run().round();

        assertEquals(all, test.counts(user));
        assertEquals(1, test.store.files.size());
        assertEquals(1, test.list.entries.size());
    }

    /** An old copy of "lost or stolen" waits for its day, and another deletion must not take it. */
    @Test
    void aFileForALaterDayStays() {
        Rows later = test.upload(user, 1);
        test.users.with(
                user,
                (tx, vault) -> {
                    test.rows.deleteFiles(tx, vault, later.upload());
                    return tx.update(OLDER, Binder.NONE);
                });
        Rows gone = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, gone.upload().value());

        test.run().round();

        assertEquals(Set.of(later.name()), test.store.files.keySet());
        assertEquals("1 1 3 1 0", test.counts(user));
        assertEquals(List.of(LISTED), test.states(user));
    }

    @Test
    void anObjectThatIsNotThereCountsAsDeleted() {
        Rows upload = test.upload(user, 1);
        test.store.files.clear();
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());

        test.run().round();

        assertEquals(NOTHING, test.counts(user));
        assertEquals(List.of(LISTED), test.states(user));
    }

    @Test
    void theRowStaysWhileS3IsAway() {
        Rows upload = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);

        List<JsonObject> lines = LogLines.of(() -> test.run().round());

        // Nobody can open the file any more, although S3 still has it.
        assertEquals("0 0 0 1 1", test.counts(user));
        assertEquals(List.of("LISTED RUNNING"), test.states(user));
        assertEquals(1, test.list.entries.size());
        assertEquals(1, lines.size());
        assertEquals("deletion_run_failed", lines.getFirst().getString("event"));
        assertEquals("unreachable", lines.getFirst().getString("failureCode"));

        test.store.fault = Optional.empty();
        test.run().round();
        assertEquals(NOTHING, test.counts(user));
        assertTrue(test.store.files.isEmpty());
        assertEquals(List.of(LISTED), test.states(user));
    }

    @Test
    void theTaskStaysWhileTheListIsAway() {
        Rows upload = test.upload(user, 1);
        test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
        test.list.fault = Optional.of(StoreFault.ACCESS_DENIED);
        LogLines.of(() -> test.run().round());
        assertEquals(List.of("OBJECTS RUNNING"), test.states(user));
        assertTrue(test.store.files.isEmpty());

        test.list.fault = Optional.empty();
        test.run().round();
        assertEquals(List.of(LISTED), test.states(user));
    }

    /** The missing entry is the worse one. But the second task does not wait for S3 again. */
    @Test
    void ofTwoFaultsTheLogShowsTheOneOfTheList() {
        for (int number = 0; number < 2; number++) {
            test.plan(user, DeletionTarget.UPLOAD, test.upload(user, 1).upload().value());
        }
        test.list.fault = Optional.of(StoreFault.NO_SUCH_BUCKET);
        test.store.fault = Optional.of(StoreFault.UNREACHABLE);

        List<JsonObject> lines = LogLines.of(() -> test.run().round());

        assertEquals(1, lines.size());
        assertEquals("no_such_bucket", lines.getFirst().getString("failureCode"));
        assertEquals(1, lines.getFirst().getInteger("count"));
        assertEquals(List.of("ROWS RUNNING", "ROWS RUNNING"), test.states(user));
    }

    @Test
    void oneBrokenFileDoesNotStopTheOthers() {
        Rows broken = test.upload(user, 1);
        Rows good = test.upload(user, 1);
        String other = test.users.add();
        Rows ofOther = test.upload(other, 1);
        test.store.broken = Optional.of(broken.name());
        test.plan(user, DeletionTarget.UPLOAD, broken.upload().value());
        test.plan(user, DeletionTarget.UPLOAD, good.upload().value());
        test.plan(other, DeletionTarget.UPLOAD, ofOther.upload().value());

        LogLines.of(() -> test.run().round());

        assertEquals("0 0 0 1 1", test.counts(user));
        assertEquals(Set.of(broken.name()), test.store.files.keySet());
        assertEquals(List.of(LISTED), test.states(other));
    }

    /** The write can still end after the deletion, so its row has to wait for it. */
    @Test
    void aFileThatIsStillWrittenKeepsTheTask() {
        Rows young = TestUploads.addUnfinished(test.users, user, 0);
        test.plan(user, DeletionTarget.UPLOAD, young.upload().value());

        test.run().round();
        assertEquals("0 0 0 1 0", test.counts(user));
        assertEquals(List.of("LISTED RUNNING"), test.states(user));

        // The write ends: it finds no upload and gives its file up.
        test.store.files.put(young.name(), new byte[1]);
        test.users.asUser(
                user,
                tx ->
                        tx.update(
                                "UPDATE vault.stored_object SET state = 'DELETE_PENDING',"
                                        + " delete_after = now()",
                                Binder.NONE));
        test.run().round();
        assertEquals(NOTHING, test.counts(user));
        assertTrue(test.store.files.isEmpty());
        assertEquals(List.of(LISTED), test.states(user));
    }

    /** The process of the write ended without a word. */
    @Test
    void aBrokenWriteGoesWithItsUpload() {
        Rows old = TestUploads.addUnfinished(test.users, user, 61);
        test.store.files.put(old.name(), new byte[1]);
        test.plan(user, DeletionTarget.UPLOAD, old.upload().value());

        test.run().round();

        assertEquals(NOTHING, test.counts(user));
        assertTrue(test.store.files.isEmpty());
    }

    private static String target(JsonObject entry) {
        return entry.getString("targetType") + " " + entry.getString("targetId");
    }

    private Instant databaseTime() {
        return test.users.asUser(
                user,
                tx ->
                        tx.one(
                                        "SELECT now()",
                                        Binder.NONE,
                                        row -> row.getObject(1, OffsetDateTime.class))
                                .orElseThrow()
                                .toInstant());
    }
}
