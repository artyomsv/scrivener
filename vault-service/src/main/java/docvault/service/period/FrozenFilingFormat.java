package docvault.service.period;

import docvault.service.content.ContentRefusedException;
import docvault.service.content.PaddedJson;
import docvault.service.content.RecordFormat;
import java.util.Optional;
import java.util.UUID;

/** The locked content of {@code vault.frozen_filing} (part 02, section 9). */
public final class FrozenFilingFormat implements RecordFormat<FrozenFilingContentV1> {

    static final String RECORD_TYPE = "frozen_filing";

    @Override
    public String recordType() {
        return RECORD_TYPE;
    }

    @Override
    public Optional<UUID> parentOf(FrozenFilingContentV1 content) {
        return Optional.of(content.filingId());
    }

    @Override
    public int newest() {
        return 1;
    }

    @Override
    public FrozenFilingContentV1 read(int formatVersion, byte[] openedContent) {
        if (formatVersion != 1) {
            throw new ContentRefusedException(ContentRefusedException.Reason.UNKNOWN_VERSION);
        }
        return PaddedJson.read(openedContent, FrozenFilingContentV1.class);
    }

    @Override
    public byte[] write(FrozenFilingContentV1 content) {
        return PaddedJson.write(content);
    }
}
