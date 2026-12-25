package docvault.service.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Stands for S3. It takes a file only as a whole, like the client of the product. */
final class MemoryStore implements ObjectStore {

    final Map<ObjectName, byte[]> files = new ConcurrentHashMap<>();

    /** Each call has this fault. */
    volatile Optional<StoreFault> fault = Optional.empty();

    @Override
    public void put(ObjectName name, long length, InputStream locked) {
        requireNoFault();
        try {
            files.put(name, new KnownLengthStream(locked, length).readAllBytes());
        } catch (IOException e) {
            throw StoreFaults.named(e);
        }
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
        return new ByteArrayInputStream(file);
    }

    private void requireNoFault() {
        fault.ifPresent(
                found -> {
                    throw new ObjectStoreException(found);
                });
    }

    @Override
    public void deleteAllVersions(ObjectName name) {
        files.remove(name);
    }

    @Override
    public List<ObjectName> list(Optional<ObjectName> after, int max) {
        throw new UnsupportedOperationException();
    }
}
