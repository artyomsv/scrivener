package docvault.service.storage;

import docvault.service.db.OneConnection;
import docvault.service.session.TestMemory;
import docvault.service.storage.TestFiles.Owner;
import docvault.service.vault.dao.TestVaults;
import docvault.service.vault.dao.VaultRef;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Writes one file and ends in the middle, without any cleaning, as after a power cut. {@link
 * StoppedWriteTest} starts it as an own process.
 */
final class StoppedWrite {

    /** Where the process ends. */
    enum Stop {
        AFTER_ROW,
        IN_CONTENT,
        AFTER_OBJECT,
        IN_LAST_TRANSACTION,
        AFTER_LAST_TRANSACTION
    }

    static final int EXIT_CODE = 7;
    static final String SECRET = "TEST_SECRET";
    static final long BYTES = 3_000_000;

    /** Calls the real storage, and ends the process before or after a write. */
    private record StoppingStore(ObjectStore store, Stop stop) implements ObjectStore {

        @Override
        public void requireOpen() {
            store.requireOpen();
        }

        @Override
        public void put(ObjectName name, long length, InputStream locked) {
            stopAt(stop, Stop.AFTER_ROW);
            store.put(name, length, locked);
            stopAt(stop, Stop.AFTER_OBJECT);
        }

        @Override
        public InputStream open(ObjectName name, long maxBytes) {
            return store.open(name, maxBytes);
        }

        @Override
        public void deleteAllVersions(ObjectName name) {
            store.deleteAllVersions(name);
        }

        @Override
        public List<ObjectName> list(Optional<ObjectName> after, int max) {
            return store.list(after, max);
        }
    }

    private StoppedWrite() {}

    /**
     * The words: where to stop, user, ID of the owner record, address of the storage, file of its
     * CA, name of its key, and then the settings of the database as name=value.
     */
    public static void main(String[] words) {
        Stop stop = Stop.valueOf(words[0]);
        Map<String, String> database = new HashMap<>();
        for (String word : List.of(words).subList(6, words.length)) {
            String[] pair = word.split("=", 2);
            database.put(pair[0], pair[1]);
        }
        StorageSettings settings =
                new StorageSettings(
                        TestObjectStore.ADDRESS,
                        "us-east-1",
                        TestObjectStore.VAULT,
                        Optional.of(Path.of(words[4])),
                        new StorageKey(words[5], System.getenv(SECRET)));
        TestVaults users = new TestVaults(new OneConnection(database, 1));
        try (TestMemory memory = new TestMemory(1, users, new OneConnection(database, 2));
                S3ObjectStore store =
                        TestObjectStore.opened(
                                S3ObjectStore.open(settings, TestObjectStore.only(words[3])))) {
            VaultRef vault = memory.open(words[1]);
            Owner owner =
                    new Owner(
                            vault,
                            memory.addSession(words[1], TestMemory.IDLE),
                            UUID.fromString(words[2]));
            ObjectStore stopping = new StoppingStore(store, stop);
            write(TestFiles.files(memory, memory.sql(), stopping), owner, stop);
        }
    }

    private static void write(StoredObjects files, Owner owner, Stop stop) {
        files.write(
                owner.vault().id(),
                owner.session(),
                TestFiles.file(owner, BYTES),
                TestFiles.during(BYTES, () -> stopAt(stop, Stop.IN_CONTENT)),
                (tx, ref, vault, file) -> stopAt(stop, Stop.IN_LAST_TRANSACTION));
        stopAt(stop, Stop.AFTER_LAST_TRANSACTION);
    }

    /** No "finally" and no shutdown hook runs. */
    private static void stopAt(Stop chosen, Stop here) {
        if (chosen == here) {
            Runtime.getRuntime().halt(EXIT_CODE);
        }
    }
}
