package docvault.service.storage;

import io.quarkus.test.Mock;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;

/** The files of {@link TestStorage} are in the memory, so there is no bucket with a marker. */
@Mock
@Singleton
public class TestOwnBuckets extends OwnBuckets {

    private final TestStorage storage;

    @Inject
    TestOwnBuckets(TestStorage storage) {
        super(new MemoryInstallation(), List::of);
        this.storage = storage;
    }

    @Override
    public Optional<StoreFault> ask() {
        return storage.memory.fault;
    }
}
