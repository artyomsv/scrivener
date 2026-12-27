package docvault.service.corpus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.corpus.ReleaseBundles.Stored;
import docvault.service.storage.ObjectName;
import docvault.service.storage.ObjectStore;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The bundles in their bucket. */
@Covers({"FR-51", "FR-61"})
class ReleaseBundlesTest {

    private static final ReleaseBundle BUNDLE = ReleaseBundle.of(List.of(BundleRows.full()));

    private final Memory store = new Memory();
    private final ReleaseBundles bundles = new ReleaseBundles(store);

    @Test
    void theSameBundleGetsTheSameHashAndANewName() {
        Stored first = bundles.store(BUNDLE);
        Stored second = bundles.store(BUNDLE);

        assertNotEquals(first.object(), second.object());
        assertArrayEquals(first.sha256(), second.sha256());
        assertEquals(2, store.files.size());
        assertEquals(BUNDLE, bundles.open(first.object(), first.sha256()));
    }

    @Test
    void aChangedFileIsRefused() {
        Stored stored = bundles.store(BUNDLE);
        store.files.get(stored.object())[20]++;

        assertThrows(
                BundleRefusedException.class, () -> bundles.open(stored.object(), stored.sha256()));
    }

    @Test
    void theStoreGetsTheLimitOfTheFile() {
        Stored stored = bundles.store(BUNDLE);

        bundles.open(stored.object(), stored.sha256());

        assertEquals(30_000_000, store.lastLimit);
    }

    /** Holds the files. S3ObjectStoreTest has the real store and its limit. */
    private static final class Memory implements ObjectStore {

        private final Map<ObjectName, byte[]> files = new HashMap<>();
        private long lastLimit;

        @Override
        public void requireOpen() {
            // It is always open.
        }

        @Override
        public void put(ObjectName name, long length, InputStream locked) {
            try {
                byte[] file = locked.readAllBytes();
                assertEquals(length, file.length);
                files.put(name, file);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public InputStream open(ObjectName name, long maxBytes) {
            lastLimit = maxBytes;
            return new ByteArrayInputStream(files.get(name));
        }

        @Override
        public void deleteAllVersions(ObjectName name) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ObjectName> list(Optional<ObjectName> after, int max) {
            throw new UnsupportedOperationException();
        }
    }
}
