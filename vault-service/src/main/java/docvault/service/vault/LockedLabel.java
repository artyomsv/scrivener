package docvault.service.vault;

import java.util.Optional;

/**
 * The locked content of one unlock method with its data key, read in one statement. So the two
 * always belong together, also while somebody else writes the next label.
 *
 * @param key empty when it is lost. Then nobody can open the content
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record LockedLabel(MethodId method, byte[] lockedContent, Optional<LockedDataKey> key) {

    @Override
    public String toString() {
        return "LockedLabel[" + method.value() + "]";
    }
}
