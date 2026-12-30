package docvault.service.storage;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

/** Stands for the list of a bucket. A page has three files. */
final class MemoryFileList implements FileList {

    private static final int PAGE = 3;

    /** The files in their order, each with its time. */
    final SequencedMap<ObjectName, Instant> files = new LinkedHashMap<>();

    /** How many keys of another form stand before the files. */
    int otherKeys;

    Instant markedAt = Instant.EPOCH;

    /** Runs before the page with this number is read. The first one is 1. */
    IntConsumer beforePage = page -> {};

    /** A file that came so long before this time. */
    ObjectName add(Instant now, Duration age) {
        ObjectName name = ObjectName.random();
        files.put(name, now.minus(age));
        return name;
    }

    /** The same, but it is the first one of the list. */
    void addFirst(Instant now, Duration age) {
        files.putFirst(ObjectName.random(), now.minus(age));
    }

    @Override
    public Instant markedAt() {
        return markedAt;
    }

    @Override
    public void visit(int size, Predicate<List<ListedFile>> page) {
        int read = 0;
        for (int number = 1; ; number++) {
            beforePage.accept(number);
            List<ListedFile> all = all();
            int end = Math.min(read + PAGE, all.size());
            boolean goesOn = page.test(all.subList(read, end));
            read = end;
            if (!goesOn || end == all.size()) {
                return;
            }
        }
    }

    private List<ListedFile> all() {
        List<ListedFile> all = new ArrayList<>();
        for (int number = 0; number < otherKeys; number++) {
            all.add(new ListedFile(Optional.empty(), Instant.EPOCH));
        }
        files.forEach((name, time) -> all.add(new ListedFile(Optional.of(name), time)));
        return List.copyOf(all);
    }

    @Override
    public boolean isThere(ObjectName name) {
        return files.containsKey(name);
    }
}
