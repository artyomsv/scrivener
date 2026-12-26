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

    @Inject
    TestStorage(StorageConfig config) {
        super(config);
    }

    @Override
    public ObjectStore files() {
        return memory;
    }

    @Override
    public DeleteList deleteList() {
        return deleted;
    }
}
