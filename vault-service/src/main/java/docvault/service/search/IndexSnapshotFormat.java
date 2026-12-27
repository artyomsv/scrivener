package docvault.service.search;

import docvault.service.content.ContentRefusedException;
import docvault.service.content.PaddedJson;
import docvault.service.content.RecordFormat;
import java.util.Optional;
import java.util.UUID;

/** The locked content of {@code vault.index_snapshot} (part 02, section 9). */
public final class IndexSnapshotFormat implements RecordFormat<IndexSnapshotContentV1> {

    @Override
    public String recordType() {
        return "index_snapshot";
    }

    @Override
    public Optional<UUID> parentOf(IndexSnapshotContentV1 content) {
        return Optional.empty();
    }

    @Override
    public int newest() {
        return 1;
    }

    @Override
    public IndexSnapshotContentV1 read(int formatVersion, byte[] openedContent) {
        if (formatVersion != 1) {
            throw new ContentRefusedException(ContentRefusedException.Reason.UNKNOWN_VERSION);
        }
        return PaddedJson.read(openedContent, IndexSnapshotContentV1.class);
    }

    @Override
    public byte[] write(IndexSnapshotContentV1 content) {
        return PaddedJson.write(content);
    }
}
