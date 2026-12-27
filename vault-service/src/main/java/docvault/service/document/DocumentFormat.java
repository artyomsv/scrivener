package docvault.service.document;

import docvault.service.content.ContentRefusedException;
import docvault.service.content.PaddedJson;
import docvault.service.content.RecordFormat;
import java.util.Optional;
import java.util.UUID;

/** The locked content of {@code vault.document} (part 02, section 9). */
public final class DocumentFormat implements RecordFormat<DocumentContentV1> {

    @Override
    public String recordType() {
        return "document";
    }

    @Override
    public Optional<UUID> parentOf(DocumentContentV1 content) {
        return Optional.of(content.uploadId());
    }

    @Override
    public int newest() {
        return 1;
    }

    @Override
    public DocumentContentV1 read(int formatVersion, byte[] openedContent) {
        if (formatVersion != 1) {
            throw new ContentRefusedException(ContentRefusedException.Reason.UNKNOWN_VERSION);
        }
        return PaddedJson.read(openedContent, DocumentContentV1.class);
    }

    @Override
    public byte[] write(DocumentContentV1 content) {
        return PaddedJson.write(content);
    }
}
