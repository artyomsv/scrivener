package docvault.service.export;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * The content of export.json (docs/spec/05, section 18.2). Another program can read it, so a change
 * of its form needs a new number.
 *
 * @param createdAt the start of part 1
 * @param originals how many originals all parts have together
 * @param documents how many rows the table of the documents has
 * @param unopened how many entries of the two tables of the vault do not open
 */
// holds content
record ExportInfo(
        int formatVersion,
        String appVersion,
        Instant createdAt,
        List<PartInfo> parts,
        int originals,
        int documents,
        int unopened,
        List<Inventory.Skipped> skipped) {

    static final String PATH = "export.json";

    static final int FORMAT_VERSION = 1;

    /**
     * One part of the plan, also with the originals that are missing.
     *
     * @param firstNumber of the originals. Missing for a part without one
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record PartInfo(
            int number, int plannedOriginals, long bytes, Integer firstNumber, Integer lastNumber) {

        static PartInfo of(ExportPlan.Part part) {
            List<ExportPlan.Original> originals = part.originals();
            boolean isEmpty = originals.isEmpty();
            return new PartInfo(
                    part.number(),
                    originals.size(),
                    part.bytes(),
                    isEmpty ? null : originals.getFirst().number(),
                    isEmpty ? null : originals.getLast().number());
        }
    }

    @Override
    public String toString() {
        return "ExportInfo[]";
    }
}
