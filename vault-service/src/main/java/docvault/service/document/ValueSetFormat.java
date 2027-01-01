package docvault.service.document;

import docvault.crypto.ContentPart;
import docvault.service.content.ContentRefusedException;
import docvault.service.content.PaddedJson;
import docvault.service.content.RecordFormat;
import java.util.Optional;
import java.util.UUID;

/** The locked content of {@code vault.value_set} (part 02, section 9). */
public final class ValueSetFormat implements RecordFormat<ValueSetContentV1> {

    @Override
    public String recordType() {
        return "value_set";
    }

    @Override
    public ContentPart part() {
        return ContentPart.VALUES;
    }

    @Override
    public boolean keepsVersions() {
        return true;
    }

    @Override
    public Optional<UUID> parentOf(ValueSetContentV1 content) {
        return Optional.of(content.documentId());
    }

    @Override
    public int newest() {
        return 1;
    }

    @Override
    public ValueSetContentV1 read(int formatVersion, byte[] openedContent) {
        if (formatVersion != 1) {
            throw new ContentRefusedException(ContentRefusedException.Reason.UNKNOWN_VERSION);
        }
        return PaddedJson.read(openedContent, ValueSetContentV1.class);
    }

    @Override
    public byte[] write(ValueSetContentV1 content) {
        return PaddedJson.write(content);
    }
}
