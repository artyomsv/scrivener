package docvault.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/ObjectStore.java, licence Apache-2.0.
/** One bucket of S3. Each request is sent once and has a time limit. */
public final class S3ObjectStore implements ObjectStore, AutoCloseable {

    /** Of each key in the bucket (docs/spec/02, section 12.1). */
    static final String PREFIX = BucketRole.VAULT.prefix();

    /** The same for each file, so it says nothing about the content. */
    private static final String CONTENT_TYPE = "application/octet-stream";

    private static final Pattern KEY =
            Pattern.compile(PREFIX + "([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})");

    private final S3Client client;
    private final String bucket;
    private final BucketGuard guard = new BucketGuard();
    private final S3Keys keys;

    /** A test gives a client whose requests it sees. */
    S3ObjectStore(S3Client client, String bucket) {
        this.client = client;
        this.bucket = bucket;
        this.keys = new S3Keys(client, bucket, PREFIX, guard);
    }

    /** Sends nothing. The first call shows if the address and the key are right. */
    public static S3ObjectStore open(StorageSettings settings) {
        return open(settings, HostLookup.SYSTEM);
    }

    static S3ObjectStore open(StorageSettings settings, HostLookup lookup) {
        return open(settings, lookup, S3Clients.WRITE_LIMIT);
    }

    /** With another L83, for a test. */
    static S3ObjectStore open(StorageSettings settings, HostLookup lookup, Duration writeLimit) {
        try {
            return new S3ObjectStore(
                    S3Clients.client(settings, lookup, writeLimit), settings.bucket());
        } catch (IOException | GeneralSecurityException e) {
            // Only the file of the CA can fail here. The text of the fault can hold its path.
            throw new ObjectStoreException(StoreFault.TLS);
        } catch (RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }

    /** Its answers open and close this store for writes and deletions. */
    MarkedBucket marked() {
        return new S3MarkedBucket(client, bucket, BucketRole.VAULT, guard);
    }

    @Override
    public void requireOpen() {
        guard.requireOpen();
    }

    @Override
    public void put(ObjectName name, long length, InputStream locked) {
        if (length < 1) {
            throw new IllegalArgumentException("a locked file has at least one byte");
        }
        PutObjectRequest request =
                PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(key(name))
                        .contentType(CONTENT_TYPE)
                        .overrideConfiguration(own -> own.apiCallTimeout(LONGEST_WRITE))
                        .build();
        ContentStreamProvider content = once(new KnownLengthStream(locked, length));
        named(() ->
                keys.put(request, RequestBody.fromContentProvider(content, length, CONTENT_TYPE)));
    }

    /** A second request would send the rest of the stream as if it was the whole one. */
    private static ContentStreamProvider once(InputStream stream) {
        AtomicBoolean isUsed = new AtomicBoolean();
        return () -> {
            if (isUsed.getAndSet(true)) {
                throw new IllegalStateException("the stream cannot be sent twice");
            }
            return stream;
        };
    }

    @Override
    public InputStream open(ObjectName name, long maxBytes) {
        if (maxBytes < 0) {
            throw new IllegalArgumentException("the limit of a read is negative");
        }
        GetObjectRequest request = GetObjectRequest.builder().bucket(bucket).key(key(name)).build();
        return named(() -> OpenedObject.of(client.getObject(request), maxBytes));
    }

    @Override
    public void deleteAllVersions(ObjectName name) {
        named(() -> {
            keys.deleteAllVersions(key(name));
            return name;
        });
    }

    @Override
    public List<ObjectName> list(Optional<ObjectName> after, int max) {
        if (max < 1) {
            throw new IllegalArgumentException("a list has at least one name");
        }
        return named(() -> keys.list(after.map(S3ObjectStore::key), max, S3ObjectStore::nameOf));
    }

    /** For the count of the files that no row names. */
    FileList fileList() {
        return new S3FileList(client, bucket, keys);
    }

    static String key(ObjectName name) {
        return PREFIX + name;
    }

    /** Skips a key of another form. Our code never writes one, and no row can name it. */
    static Optional<ObjectName> nameOf(String key) {
        return Optional.of(KEY.matcher(key))
                .filter(form -> form.matches())
                .map(form -> new ObjectName(UUID.fromString(form.group(1))));
    }

    @Override
    public void close() {
        client.close();
    }

    /** All faults, not only those of the library: each text could hold the address. */
    static <T> T named(Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }
}
