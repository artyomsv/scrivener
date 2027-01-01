package docvault.service.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** Stands for S3. It takes a file only as a whole, like the client of the product. */
public final class MemoryStore implements ObjectStore {

    public final Map<ObjectName, byte[]> files = new ConcurrentHashMap<>();

    /** Each call has this fault. */
    public volatile Optional<StoreFault> fault = Optional.empty();

    /** Only the end of a write has this fault. The question before it says that all is well. */
    public volatile Optional<StoreFault> faultOfWrite = Optional.empty();

    /** The deletion of this file alone has a fault. */
    public volatile Optional<ObjectName> broken = Optional.empty();

    /** The whole file has come, and its records are not written yet. */
    public volatile Consumer<ObjectName> afterPut = name -> {};

    /** What comes in the place of the content of a file while somebody reads it. */
    public volatile UnaryOperator<InputStream> reading = UnaryOperator.identity();

    public volatile Consumer<ObjectName> beforeDelete = name -> {};
    public volatile Consumer<ObjectName> afterDelete = name -> {};

    @Override
    public void put(ObjectName name, long length, InputStream locked) {
        requireNoFault();
        try {
            byte[] file = new KnownLengthStream(locked, length).readAllBytes();
            throwIfThere(faultOfWrite);
            files.put(name, file);
        } catch (IOException e) {
            throw StoreFaults.named(e);
        }
        afterPut.accept(name);
    }

    @Override
    public InputStream open(ObjectName name, long maxBytes) {
        requireNoFault();
        byte[] file = files.get(name);
        if (file == null) {
            throw new ObjectStoreException(StoreFault.NO_SUCH_OBJECT);
        }
        if (file.length > maxBytes) {
            throw new ObjectStoreException(StoreFault.TOO_LARGE);
        }
        return reading.apply(new ByteArrayInputStream(file));
    }

    @Override
    public void requireOpen() {
        requireNoFault();
    }

    private void requireNoFault() {
        throwIfThere(fault);
    }

    private static void throwIfThere(Optional<StoreFault> fault) {
        fault.ifPresent(found -> {
            throw new ObjectStoreException(found);
        });
    }

    @Override
    public void deleteAllVersions(ObjectName name) {
        beforeDelete.accept(name);
        requireNoFault();
        if (broken.equals(Optional.of(name))) {
            throw new ObjectStoreException(StoreFault.OTHER);
        }
        files.remove(name);
        afterDelete.accept(name);
    }

    @Override
    public List<ObjectName> list(Optional<ObjectName> after, int max) {
        requireNoFault();
        return files.keySet().stream()
                .filter(name ->
                        after.isEmpty() || name.toString().compareTo(after.get().toString()) > 0)
                .sorted(Comparator.comparing(ObjectName::toString))
                .limit(max)
                .toList();
    }
}
