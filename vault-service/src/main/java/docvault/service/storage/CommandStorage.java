package docvault.service.storage;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The storage for a command that runs without the service, with the variables of the service. */
public final class CommandStorage implements AutoCloseable {

    private record Settings(Map<String, String> environment)
            implements StorageConfig, StorageConfig.Buckets {

        private Optional<String> value(String name) {
            return Optional.ofNullable(environment.get("DOCVAULT_STORAGE_" + name))
                    .filter(value -> !value.isBlank());
        }

        @Override
        public Optional<String> endpoint() {
            return value("ENDPOINT");
        }

        @Override
        public Optional<String> region() {
            return value("REGION");
        }

        @Override
        public Optional<Path> ca() {
            return value("CA").map(Path::of);
        }

        @Override
        public Optional<String> keyId() {
            return value("KEY_ID");
        }

        @Override
        public Optional<Path> secretFile() {
            return value("SECRET_FILE").map(Path::of);
        }

        @Override
        public Buckets buckets() {
            return this;
        }

        @Override
        public Optional<String> vault() {
            return value("BUCKETS_VAULT");
        }

        @Override
        public Optional<String> control() {
            return value("BUCKETS_CONTROL");
        }

        /** The other variables hold no secret, but nobody needs them in a text. */
        @Override
        public String toString() {
            return "Settings";
        }
    }

    private final Storage storage;

    private CommandStorage(Storage storage) {
        this.storage = storage;
    }

    /** Sends nothing. Empty when a value is missing or has a wrong form. */
    public static Optional<CommandStorage> open(Map<String, String> environment) {
        CommandStorage opened = new CommandStorage(new Storage(new Settings(environment)));
        if (opened.storage.open()) {
            return Optional.of(opened);
        }
        opened.close();
        return Optional.empty();
    }

    /** In the bucket "control". */
    public DeleteList deleteList() {
        return storage.deleteList();
    }

    List<MarkedBucket> buckets() {
        return storage.buckets();
    }

    @Override
    public void close() {
        storage.close();
    }
}
