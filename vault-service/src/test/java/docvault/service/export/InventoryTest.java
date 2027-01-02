package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.KeptOriginal;
import docvault.service.document.KeptOriginal.Missing;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.document.KeptOriginal.Whole;
import docvault.service.document.ListedPapers.ListedUpload;
import docvault.service.document.StoredOriginals.StoredOriginal;
import docvault.service.document.UploadId;
import docvault.service.export.Inventory.Place;
import docvault.service.export.Inventory.Skipped;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-DOC-21: each upload has a place or a reason, and never both or none. */
@Covers("FR-09")
class InventoryTest {

    private static final UploadId FIRST = new UploadId(new UUID(0, 1));
    private static final UploadId SECOND = new UploadId(new UUID(0, 2));
    private static final UploadId THIRD = new UploadId(new UUID(0, 3));

    private static ExportPlan plan(UploadId... uploads) {
        return ExportPlan.of(
                List.of(uploads).stream().map(id -> new StoredOriginal(id, 1, 1)).toList(), 1);
    }

    private static ListedUpload listed(UploadId id, Reason... reason) {
        return new ListedUpload(
                id, Optional.of("TEST-letter.pdf"), List.of(reason).stream().findFirst());
    }

    @Test
    void theNumberAndThePartAreThoseOfThePlan() {
        Inventory inventory =
                new Inventory(
                        plan(FIRST, SECOND), List.of(listed(FIRST), listed(SECOND)), Map.of());

        assertEquals(
                Optional.of(new Place(2, "originals/00002_TEST-letter.pdf")),
                inventory.placeOf(SECOND));
        assertEquals(Optional.empty(), inventory.reasonOf(SECOND));
        assertEquals(2, inventory.given());
        assertEquals(List.of(), inventory.skipped());
    }

    /** The record of the upload knows more than the plan and more than the file. */
    @Test
    void theRecordGivesTheReasonFirst() {
        Inventory inventory =
                new Inventory(
                        plan(FIRST),
                        List.of(
                                listed(FIRST, Reason.VIRUS_FOUND),
                                listed(SECOND, Reason.NOT_COMPLETE),
                                listed(THIRD)),
                        Map.of(FIRST, Reason.FILE_DAMAGED));

        assertEquals(
                List.of(
                        new Skipped(1, FIRST.value(), "TEST-letter.pdf", "virus_found"),
                        new Skipped(null, SECOND.value(), "TEST-letter.pdf", "not_complete"),
                        new Skipped(null, THIRD.value(), "TEST-letter.pdf", "after_plan")),
                inventory.skipped());
        assertEquals(0, inventory.given());
    }

    /** The files were asked for first. Then one upload was deleted, and one was blocked. */
    @Test
    void thePartGivesNoFileThatTheListsDoNotHave() {
        List<UploadId> uploads = List.of(FIRST, SECOND, THIRD);
        KeptOriginal whole = new Whole("TEST-letter.pdf", 1, null);
        Inventory inventory =
                new Inventory(
                        plan(FIRST, SECOND, THIRD),
                        List.of(listed(SECOND, Reason.VIRUS_FOUND), listed(THIRD)),
                        Map.of());

        assertEquals(
                List.of(
                        new Missing(Optional.empty(), Reason.DELETED),
                        new Missing(Optional.of("TEST-letter.pdf"), Reason.VIRUS_FOUND),
                        whole),
                inventory.agreed(uploads, List.of(whole, whole, whole)));
    }

    @Test
    void whatOnlyThePlanHasIsDeleted() {
        Inventory inventory =
                new Inventory(
                        plan(FIRST, SECOND),
                        List.of(listed(SECOND)),
                        Map.of(SECOND, Reason.FILE_DAMAGED));

        assertEquals(Optional.of(Reason.DELETED), inventory.reasonOf(FIRST));
        assertEquals(Optional.of(Reason.FILE_DAMAGED), inventory.reasonOf(SECOND));
        assertEquals(Optional.empty(), inventory.placeOf(SECOND));
        assertEquals(
                List.of(
                        new Skipped(2, SECOND.value(), "TEST-letter.pdf", "file_damaged"),
                        new Skipped(1, FIRST.value(), null, "deleted")),
                inventory.skipped());
    }
}
