package docvault.service.deletion;

/** What one round of {@link ObjectPurge} did. */
final class PurgeResult {

    private long gone;
    private long faults;
    private RuntimeException first;

    void addGone(long files) {
        gone += files;
    }

    void add(RuntimeException fault) {
        faults++;
        if (first == null) {
            first = fault;
        }
    }

    boolean isGood() {
        return faults == 0;
    }

    long gone() {
        return gone;
    }

    long faults() {
        return faults;
    }

    /** Null after a good round. */
    RuntimeException first() {
        return first;
    }
}
