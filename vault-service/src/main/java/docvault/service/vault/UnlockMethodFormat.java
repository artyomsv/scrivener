package docvault.service.vault;

import docvault.service.content.ContentRefusedException;
import docvault.service.content.PaddedJson;
import docvault.service.content.RecordFormat;
import java.util.Optional;
import java.util.UUID;

/** The locked content of {@code vault.unlock_method} (part 02, section 9). */
public final class UnlockMethodFormat implements RecordFormat<UnlockMethodContentV1> {

    @Override
    public String recordType() {
        return "unlock_method";
    }

    @Override
    public Optional<UUID> parentOf(UnlockMethodContentV1 content) {
        return Optional.empty();
    }

    @Override
    public int newest() {
        return 1;
    }

    @Override
    public UnlockMethodContentV1 read(int formatVersion, byte[] openedContent) {
        if (formatVersion != 1) {
            throw new ContentRefusedException(ContentRefusedException.Reason.UNKNOWN_VERSION);
        }
        return PaddedJson.read(openedContent, UnlockMethodContentV1.class);
    }

    @Override
    public byte[] write(UnlockMethodContentV1 content) {
        return PaddedJson.write(content);
    }
}
