package docvault.service.storage;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Stands for one bucket and its guard. */
final class MemoryBucket implements MarkedBucket {

    final BucketGuard guard = new BucketGuard();

    private final BucketRole role;

    /** The text of the marker. */
    Optional<byte[]> text = Optional.empty();

    boolean isUnused = true;
    final Set<FileSign> files = EnumSet.noneOf(FileSign.class);
    Optional<StoreFault> fault = Optional.empty();
    Optional<StoreFault> faultOfVersions = Optional.empty();
    Optional<StoreFault> faultOfWrites = Optional.empty();
    int questionsForVersions;
    int writes;

    MemoryBucket(BucketRole role) {
        this.role = role;
    }

    void hold(UUID installation, BucketRole held) {
        text = Optional.of(new BucketMarker(installation, held).json());
    }

    void holdText(String other) {
        text = Optional.of(other.getBytes(StandardCharsets.UTF_8));
    }

    boolean isMarkerOf(UUID installation) {
        return marker().to(new BucketMarker(installation, role)) == FoundMarker.Answer.OURS;
    }

    /** The code of the closed guard, or "open". */
    String guard() {
        try {
            guard.requireOpen();
            return "open";
        } catch (ObjectStoreException e) {
            return e.fault().toString();
        }
    }

    @Override
    public BucketRole role() {
        return role;
    }

    @Override
    public FoundMarker marker() {
        refuse(fault);
        return text.map(FoundMarker::of).orElse(FoundMarker.NOTHING);
    }

    @Override
    public boolean isUnused() {
        refuse(fault);
        return isUnused;
    }

    @Override
    public void writeFirst(BucketMarker marker) {
        if (text.isEmpty()) {
            write(marker);
        }
    }

    @Override
    public void write(BucketMarker marker) {
        refuse(faultOfWrites);
        writes++;
        text = Optional.of(marker.json());
    }

    @Override
    public void requireVersions() {
        questionsForVersions++;
        refuse(faultOfVersions);
    }

    @Override
    public boolean holds(FileSign sign) {
        refuse(fault);
        return files.contains(sign);
    }

    @Override
    public long countFiles() {
        return isUnused ? 0 : 1;
    }

    @Override
    public void answered(Optional<StoreFault> newest) {
        guard.answered(newest);
    }

    private static void refuse(Optional<StoreFault> fault) {
        fault.ifPresent(found -> {
            throw new ObjectStoreException(found);
        });
    }
}
