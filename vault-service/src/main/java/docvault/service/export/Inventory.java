package docvault.service.export;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.document.KeptOriginal;
import docvault.service.document.KeptOriginal.Missing;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.document.ListedPapers.ListedUpload;
import docvault.service.document.UploadId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Each upload of the vault and of the plan at the start of part 1: where its original is in the
 * export, or why it is not there. So no upload is missing in silence (docs/spec/05, section 18.2).
 */
final class Inventory {

    /** Where an original is. */
    // holds content
    record Place(int part, String path) {
        @Override
        public String toString() {
            return "Place[]";
        }
    }

    /**
     * An upload without its original. This is its form in export.json.
     *
     * @param number the one of the plan. Missing when the plan does not have it
     * @param name missing when nobody can read it
     */
    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Skipped(Integer number, UUID upload, String name, String reason) {
        @Override
        public String toString() {
            return "Skipped[]";
        }
    }

    private record Planned(int part, int number) {}

    private final Map<UploadId, Place> places = new HashMap<>();
    private final Map<UploadId, Missing> missing = new HashMap<>();
    private final List<Skipped> skipped = new ArrayList<>();

    /**
     * @param uploads all that the vault has now
     * @param lost what is known of a file, and its record does not say it
     */
    Inventory(ExportPlan plan, List<ListedUpload> uploads, Map<UploadId, Reason> lost) {
        Map<UploadId, Planned> planned = new HashMap<>();
        for (ExportPlan.Part part : plan.parts()) {
            for (ExportPlan.Original original : part.originals()) {
                planned.put(original.upload(), new Planned(part.number(), original.number()));
            }
        }
        for (ListedUpload upload : uploads) {
            add(upload, Optional.ofNullable(planned.get(upload.id())), lost);
        }
        for (ExportPlan.Part part : plan.parts()) {
            for (ExportPlan.Original original : part.originals()) {
                addDeleted(original);
            }
        }
    }

    private void add(ListedUpload upload, Optional<Planned> planned, Map<UploadId, Reason> lost) {
        Optional<Reason> reason =
                upload.reason()
                        .or(() -> Optional.ofNullable(lost.get(upload.id())))
                        .or(() ->
                                planned.isEmpty()
                                        ? Optional.of(Reason.AFTER_PLAN)
                                        : Optional.empty());
        if (reason.isPresent()) {
            skip(upload.id(), planned.map(Planned::number), upload.name(), reason.get());
            return;
        }
        Planned place = planned.orElseThrow();
        // Without a reason the record is open, so it has a name.
        String path = ExportFileName.pathOf(place.number(), upload.name().orElseThrow());
        places.put(upload.id(), new Place(place.part(), path));
    }

    private void addDeleted(ExportPlan.Original original) {
        UploadId upload = original.upload();
        if (!places.containsKey(upload) && !missing.containsKey(upload)) {
            skip(upload, Optional.of(original.number()), Optional.empty(), Reason.DELETED);
        }
    }

    private void skip(
            UploadId upload, Optional<Integer> number, Optional<String> name, Reason reason) {
        missing.put(upload, new Missing(name, reason));
        skipped.add(
                new Skipped(
                        number.orElse(null), upload.value(), name.orElse(null), reason.toString()));
    }

    /** Empty when the export does not have the original. */
    Optional<Place> placeOf(UploadId upload) {
        return Optional.ofNullable(places.get(upload));
    }

    /** Empty when the export has the original. */
    Optional<Reason> reasonOf(UploadId upload) {
        return Optional.ofNullable(missing.get(upload)).map(Missing::reason);
    }

    /**
     * What the part shall do with these originals. An upload can change between the question for
     * its file and the one for the lists. Then the part gives no file that the lists do not have.
     *
     * @param kept one for each upload, in the same order
     */
    List<KeptOriginal> agreed(List<UploadId> uploads, List<KeptOriginal> kept) {
        List<KeptOriginal> agreed = new ArrayList<>();
        for (int place = 0; place < kept.size(); place++) {
            Missing known = missing.get(uploads.get(place));
            boolean isDeleted = known != null && known.reason() == Reason.DELETED;
            agreed.add(isDeleted ? known : kept.get(place));
        }
        return agreed;
    }

    /** How many originals all parts have. */
    int given() {
        return places.size();
    }

    List<Skipped> skipped() {
        return List.copyOf(skipped);
    }
}
