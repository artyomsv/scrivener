package docvault.service.session;

import docvault.crypto.KeyBytes;
import java.util.Optional;

/**
 * The tested keys of a vault that opens now. The caller closes them.
 *
 * @param old the key of the epoch before, only while a key change runs (docs/spec/01, section 16.1)
 */
// holds content
public record VaultKeys(KeyBytes current, Optional<KeyBytes> old) {

    /** For a vault without a running key change. */
    public static VaultKeys only(KeyBytes current) {
        return new VaultKeys(current, Optional.empty());
    }

    @Override
    public String toString() {
        return "VaultKeys";
    }
}
