package docvault.service.document;

import docvault.service.content.ContentRefusedException;
import docvault.service.content.PaddedJson;
import docvault.service.content.RecordFormat;
import java.util.Optional;
import java.util.UUID;

/** The locked content of {@code vault.upload} (part 02, section 9). */
public final class UploadFormat implements RecordFormat<UploadContentV1> {

    @Override
    public String recordType() {
        return "upload";
    }

    @Override
    public Optional<UUID> parentOf(UploadContentV1 content) {
        return content.objectId();
    }

    @Override
    public int newest() {
        return 1;
    }

    @Override
    public UploadContentV1 read(int formatVersion, byte[] openedContent) {
        if (formatVersion != 1) {
            throw new ContentRefusedException(ContentRefusedException.Reason.UNKNOWN_VERSION);
        }
        return PaddedJson.read(openedContent, UploadContentV1.class);
    }

    @Override
    public byte[] write(UploadContentV1 content) {
        return PaddedJson.write(content);
    }
}
