package docvault.service.storage;

import java.util.Optional;

/**
 * Lets a write or a deletion into a bucket only when the last answer said that it is ours
 * (docs/spec/02, section 12.4). An empty list of versions counts as a deleted file, so a wrong
 * bucket would lose the rows of files that stay in the right one.
 */
final class BucketGuard {

    /** Closed until the first good answer. */
    private volatile Optional<StoreFault> fault = Optional.of(StoreFault.UNREACHABLE);

    /**
     * @param newest empty when the bucket is ours
     */
    void answered(Optional<StoreFault> newest) {
        fault = newest;
    }

    /** Each call that changes something in the bucket asks this first. */
    void requireOpen() {
        fault.ifPresent(found -> {
            throw new ObjectStoreException(found);
        });
    }
}
