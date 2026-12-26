package docvault.service.vault;

/**
 * The locked content of one unlock method with its data key, read in one statement. So the two
 * always belong together, also while somebody else writes the next label.
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record LockedLabel(MethodId method, byte[] lockedContent, LockedDataKey key) {

    @Override
    public String toString() {
        return "LockedLabel[" + method.value() + "]";
    }
}
