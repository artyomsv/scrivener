package docvault.service.search;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The list of the saved files of an index (part 02, section 9; part 05, section 14.4).
 *
 * @param indexVersion {@link docvault.text.TextAnalyzer#INDEX_VERSION} as a text. Files of another
 *     version are never read
 * @param recordVersions a hash over the ID and the version of each record in the index
 */
// holds content
public record IndexSnapshotContentV1(
        String indexVersion, List<IndexFile> files, String recordVersions) {

    /**
     * One file of Lucene.
     *
     * @param name the one that Lucene gave
     * @param objectId the stored object with its content
     * @param bytes the size before the padding
     * @param sha256 of the content, in hex
     */
    // holds content
    public record IndexFile(String name, UUID objectId, long bytes, String sha256) {

        public IndexFile {
            Objects.requireNonNull(name);
            Objects.requireNonNull(objectId);
            Objects.requireNonNull(sha256);
        }

        @Override
        public String toString() {
            return "IndexFile[" + bytes + " bytes]";
        }
    }

    public IndexSnapshotContentV1 {
        Objects.requireNonNull(indexVersion);
        files = List.copyOf(files);
        Objects.requireNonNull(recordVersions);
    }

    @Override
    public String toString() {
        return "IndexSnapshotContentV1[files " + files.size() + "]";
    }
}
