package docvault.service.storage;

import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

/** The two buckets that the service uses, with the key "app" (docs/spec/02, section 12). */
@Singleton
public class Storage {

    private final StorageConfig config;

    private S3ObjectStore files;
    private S3DeleteList deleteList;

    @Inject
    Storage(StorageConfig config) {
        this.config = config;
    }

    /**
     * Makes both clients and sends nothing. The answer is false when a value is missing or has a
     * wrong form, when a file is missing or empty, or when both buckets have one name: then the
     * delete list would be in the backup of the files. The start checks call it once, before all
     * other work.
     */
    public boolean open() {
        try {
            String vault = given(config.buckets().vault());
            String control = given(config.buckets().control());
            if (vault.equals(control)) {
                return false;
            }
            StorageKey key =
                    new StorageKey(
                            given(config.keyId()),
                            Files.readString(given(config.secretFile())).strip());
            files = S3ObjectStore.open(settings(vault, key));
            deleteList = S3DeleteList.open(settings(control, key));
            return true;
        } catch (IOException | IllegalArgumentException | ObjectStoreException e) {
            return false;
        }
    }

    private StorageSettings settings(String bucket, StorageKey key) {
        return new StorageSettings(
                given(config.endpoint()), given(config.region()), bucket, config.ca(), key);
    }

    private static <T> T given(Optional<T> value) {
        return value.orElseThrow(() -> new IllegalArgumentException("a value of S3 is missing"));
    }

    /** The locked files in the bucket "vault". */
    public ObjectStore files() {
        return files;
    }

    /** In the bucket "control". */
    public DeleteList deleteList() {
        return deleteList;
    }

    /** Of the same bucket. */
    FileList fileList() {
        return files.fileList();
    }

    /** Both, with their markers. */
    List<MarkedBucket> buckets() {
        return List.of(files.marked(), deleteList.marked());
    }

    @PreDestroy
    void close() {
        if (files != null) {
            files.close();
        }
        if (deleteList != null) {
            deleteList.close();
        }
    }
}
