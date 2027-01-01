package docvault.service.export;

import docvault.service.document.StoredOriginals.StoredOriginal;
import docvault.service.document.UploadId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What one export gives (docs/spec/05, section 18.1). It stays in the memory after a lock, so it
 * has only IDs, versions and numbers: no name of a file, no content and no key.
 */
public record ExportPlan(ExportId id, List<Part> parts) {

    /**
     * One file for the browser.
     *
     * @param number from 1
     */
    public record Part(int number, List<Original> originals) {

        public Part {
            originals = List.copyOf(originals);
        }

        /** Without the texts and the tables, so it is only about the size of the ZIP. */
        public long bytes() {
            return originals.stream().mapToLong(Original::bytes).sum();
        }

        @Override
        public String toString() {
            return "Part[]";
        }
    }

    /**
     * The original of one upload.
     *
     * @param number from 1, over all parts. The name in the ZIP starts with it
     * @param version the one of the upload when the plan was made
     */
    public record Original(int number, UploadId upload, int version, long bytes) {

        @Override
        public String toString() {
            return "Original[]";
        }
    }

    public ExportPlan {
        parts = List.copyOf(parts);
    }

    /**
     * Cuts the originals into parts and keeps their order. An original is never cut, so a larger
     * one than "mostBytes" gets a part of its own. There is always a part 1, because it also holds
     * the tables.
     *
     * @param mostBytes L64
     */
    static ExportPlan of(List<StoredOriginal> stored, long mostBytes) {
        List<Part> parts = new ArrayList<>();
        List<Original> part = new ArrayList<>();
        long bytes = 0;
        int number = 0;
        for (StoredOriginal next : stored) {
            if (!part.isEmpty() && bytes + next.bytes() > mostBytes) {
                parts.add(new Part(parts.size() + 1, part));
                part = new ArrayList<>();
                bytes = 0;
            }
            number++;
            part.add(new Original(number, next.upload(), next.version(), next.bytes()));
            bytes += next.bytes();
        }
        parts.add(new Part(parts.size() + 1, part));
        return new ExportPlan(new ExportId(UUID.randomUUID()), parts);
    }

    @Override
    public String toString() {
        return "ExportPlan[]";
    }
}
