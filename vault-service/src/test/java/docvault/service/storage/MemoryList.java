package docvault.service.storage;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Stands for the delete list in S3. */
public final class MemoryList implements DeleteList {

    /** The text of each entry. A second try on another day gives the same name. */
    public final Map<UUID, String> entries = new ConcurrentHashMap<>();

    public volatile Optional<StoreFault> fault = Optional.empty();
    public volatile Runnable before = () -> {};
    public volatile Runnable after = () -> {};

    @Override
    public void add(LocalDate day, UUID name, byte[] entry) {
        before.run();
        fault.ifPresent(found -> {
            throw new ObjectStoreException(found);
        });
        entries.put(name, new String(entry, StandardCharsets.UTF_8));
        after.run();
    }

    @Override
    public void check() {
        before.run();
        fault.ifPresent(found -> {
            throw new ObjectStoreException(found);
        });
    }
}
