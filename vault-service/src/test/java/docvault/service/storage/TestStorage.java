package docvault.service.storage;

import io.quarkus.test.Mock;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * The storage of the tests of Quarkus. The values of the configuration are checked as in the
 * product, but the files stay in the memory. DeletionAtStartTest has the real storage, and
 * TestOwnBuckets stands for the markers.
 */
@Mock
@Singleton
public class TestStorage extends Storage {

    public final MemoryStore memory = new MemoryStore();
    public final MemoryList deleted = new MemoryList();

    /** Null while the memory is in use. */
    private volatile ObjectStore realFiles;

    private volatile DeleteList realList;

    @Inject
    TestStorage(StorageConfig config) {
        super(config);
    }

    /** From now on the service uses a real storage in the place of the memory. */
    public void use(S3ObjectStore files, S3DeleteList list) {
        realFiles = files;
        realList = list;
    }

    public void useTheMemory() {
        realFiles = null;
        realList = null;
    }

    @Override
    public ObjectStore files() {
        ObjectStore real = realFiles;
        return real == null ? memory : real;
    }

    @Override
    public DeleteList deleteList() {
        DeleteList real = realList;
        return real == null ? deleted : real;
    }
}
