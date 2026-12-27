package docvault.service.period;

import docvault.service.content.ContentRefusedException;
import docvault.service.content.PaddedJson;
import docvault.service.content.RecordFormat;
import java.util.Optional;
import java.util.UUID;

/** The locked content of {@code vault.filing} (part 02, section 9). */
public final class FilingFormat implements RecordFormat<FilingContentV1> {

    @Override
    public String recordType() {
        return "filing";
    }

    @Override
    public Optional<UUID> parentOf(FilingContentV1 content) {
        return Optional.of(content.periodId());
    }

    @Override
    public int newest() {
        return 1;
    }

    @Override
    public FilingContentV1 read(int formatVersion, byte[] openedContent) {
        if (formatVersion != 1) {
            throw new ContentRefusedException(ContentRefusedException.Reason.UNKNOWN_VERSION);
        }
        return PaddedJson.read(openedContent, FilingContentV1.class);
    }

    @Override
    public byte[] write(FilingContentV1 content) {
        return PaddedJson.write(content);
    }
}
