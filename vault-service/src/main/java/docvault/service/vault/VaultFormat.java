package docvault.service.vault;

import docvault.service.content.ContentRefusedException;
import docvault.service.content.PaddedJson;
import docvault.service.content.RecordFormat;
import java.util.Optional;
import java.util.UUID;

/** The locked content of {@code vault.vault} (part 02, section 9). */
public final class VaultFormat implements RecordFormat<VaultContentV1> {

    @Override
    public String recordType() {
        return "vault";
    }

    @Override
    public Optional<UUID> parentOf(VaultContentV1 content) {
        return Optional.empty();
    }

    @Override
    public int newest() {
        return 1;
    }

    @Override
    public VaultContentV1 read(int formatVersion, byte[] openedContent) {
        if (formatVersion != 1) {
            throw new ContentRefusedException(ContentRefusedException.Reason.UNKNOWN_VERSION);
        }
        return PaddedJson.read(openedContent, VaultContentV1.class);
    }

    @Override
    public byte[] write(VaultContentV1 content) {
        return PaddedJson.write(content);
    }
}
