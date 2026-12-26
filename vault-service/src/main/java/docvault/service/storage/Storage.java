package docvault.service.storage;

import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.nio.file.Files;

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
     * Makes both clients and sends nothing. The answer is false when a value has a wrong form, or a
     * file is missing or empty. The start checks call it once, before all other work.
     */
    public boolean open() {
        try {
            StorageKey key =
                    new StorageKey(config.keyId(), Files.readString(config.secretFile()).strip());
            files = S3ObjectStore.open(settings(config.buckets().vault(), key));
            deleteList = S3DeleteList.open(settings(config.buckets().control(), key));
            return true;
        } catch (IOException | IllegalArgumentException | ObjectStoreException e) {
            return false;
        }
    }

    private StorageSettings settings(String bucket, StorageKey key) {
        return new StorageSettings(config.endpoint(), config.region(), bucket, config.ca(), key);
    }

    /** The locked files in the bucket "vault". */
    public ObjectStore files() {
        return files;
    }

    /** In the bucket "control". */
    public DeleteList deleteList() {
        return deleteList;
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
