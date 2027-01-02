package docvault.service.storage;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The files of one long work, each with its open data key. The work closes it at each of its ends.
 * Only one thread uses it.
 */
public final class KeptFiles implements AutoCloseable {

    private final Map<ObjectId, KeptFile> files = new HashMap<>();

    /** A transaction can run twice. Then the key of the first try goes here. */
    void add(KeptFile file) {
        KeptFile before = files.put(file.id(), file);
        if (before != null) {
            before.close();
        }
    }

    /** Empty for a file that is not complete any more, or whose data key is lost. */
    public Optional<KeptFile> of(ObjectId id) {
        return Optional.ofNullable(files.get(id));
    }

    @Override
    public void close() {
        files.values().forEach(KeptFile::close);
    }
}
