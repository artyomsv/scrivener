package docvault.service.storage;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Stands for the delete list in S3. */
public final class MemoryList implements DeleteList {

    /** The text of each entry. A second try on another day gives the same name. */
    public final Map<UUID, String> entries = new ConcurrentHashMap<>();

    public final Set<DeleteListFile> files = ConcurrentHashMap.newKeySet();

    public volatile Optional<StoreFault> fault = Optional.empty();

    /** The keys of another form in the bucket. */
    public volatile int otherKeys;

    /** This file has more bytes than an entry can have. */
    public volatile Optional<UUID> tooLarge = Optional.empty();

    /** S3 does not give out these files, and it gives all others. */
    public final Map<UUID, StoreFault> faultOf = new ConcurrentHashMap<>();

    public volatile Runnable beforeRead = () -> {};
    public volatile Runnable before = () -> {};
    public volatile Runnable after = () -> {};

    @Override
    public void add(LocalDate day, UUID name, byte[] entry) {
        before.run();
        requireNoFault();
        entries.put(name, new String(entry, StandardCharsets.UTF_8));
        files.add(new DeleteListFile(day, name));
        after.run();
    }

    @Override
    public Optional<byte[]> read(LocalDate day, UUID name) {
        beforeRead.run();
        requireNoFault();
        if (faultOf.containsKey(name)) {
            throw new ObjectStoreException(faultOf.get(name));
        }
        if (tooLarge.filter(name::equals).isPresent()) {
            throw new ObjectStoreException(StoreFault.TOO_LARGE);
        }
        return Optional.ofNullable(entries.get(name))
                .map(entry -> entry.getBytes(StandardCharsets.UTF_8));
    }

    private void requireNoFault() {
        fault.ifPresent(found -> {
            throw new ObjectStoreException(found);
        });
    }

    @Override
    public List<DeleteListFile> before(LocalDate day, Optional<DeleteListFile> last, int max) {
        requireNoFault();
        return files.stream()
                .filter(file -> file.day().isBefore(day))
                .filter(file -> last.isEmpty() || key(file).compareTo(key(last.get())) > 0)
                .sorted(Comparator.comparing(MemoryList::key))
                .limit(max)
                .toList();
    }

    @Override
    public DeleteListNames names(int max) {
        requireNoFault();
        List<DeleteListFile> sorted =
                files.stream().sorted(Comparator.comparing(MemoryList::key)).limit(max).toList();
        return new DeleteListNames(sorted, otherKeys);
    }

    private static String key(DeleteListFile file) {
        return file.day() + "/" + file.name();
    }

    @Override
    public void delete(DeleteListFile file) {
        requireNoFault();
        files.remove(file);
    }
}
