package docvault.service.storage;

import java.util.Optional;

/**
 * One bucket and its marker (docs/spec/02, section 12.4). Each fault of S3 is an {@link
 * ObjectStoreException}.
 */
interface MarkedBucket {

    BucketRole role();

    FoundMarker marker();

    /**
     * True when nothing of anybody is in the bucket, also no old version and no delete mark. Our
     * marker with one version does not count, and in "control" the notes of the backup job.
     */
    boolean isUnused();

    /** Writes only if no marker is there. When another instance was faster, nothing happens. */
    void writeFirst(BucketMarker marker);

    /** Replaces the marker. */
    void write(BucketMarker marker);

    /** A deletion needs the list of versions, and the marker proves only the right to read. */
    void requireVersions();

    /** True when at least one file has this sign. Old versions do not count. */
    boolean holds(FileSign sign);

    /** The files that the service wrote there. */
    long countFiles();

    /** Opens the guard of this bucket, or closes it with this fault. */
    void answered(Optional<StoreFault> fault);
}
