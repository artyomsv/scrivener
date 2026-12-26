package docvault.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteMarkerEntry;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ObjectVersion;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/ObjectStore.java, licence Apache-2.0.
/** One bucket of S3. Each request is sent once and has a time limit. */
public final class S3ObjectStore implements ObjectStore, AutoCloseable {

    /** Of each key in the bucket (docs/spec/02, section 12.1). */
    static final String PREFIX = BucketRole.VAULT.prefix();

    /** The same for each file, so it says nothing about the content. */
    private static final String CONTENT_TYPE = "application/octet-stream";

    /**
     * For one whole write. The browser sends the bytes at the same time, so a slow line counts too.
     * It is shorter than L18, so nobody deletes an object that is still written.
     */
    private static final Duration WRITE_LIMIT = Duration.ofMinutes(30);

    /** S3 gives not more names in one answer. */
    private static final int MOST_NAMES = 1_000;

    /**
     * Each round deletes up to {@link #MOST_NAMES} versions. More rounds mean that it never ends.
     */
    private static final int MOST_ROUNDS = 100;

    private static final Pattern KEY =
            Pattern.compile(PREFIX + "([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})");

    private final S3Client client;
    private final String bucket;
    private final BucketGuard guard = new BucketGuard();

    private S3ObjectStore(S3Client client, String bucket) {
        this.client = client;
        this.bucket = bucket;
    }

    /** Sends nothing. The first call shows if the address and the key are right. */
    public static S3ObjectStore open(StorageSettings settings) {
        return open(settings, HostLookup.SYSTEM);
    }

    static S3ObjectStore open(StorageSettings settings, HostLookup lookup) {
        try {
            return new S3ObjectStore(S3Clients.client(settings, lookup), settings.bucket());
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
        guard.requireOpen();
        PutObjectRequest request =
                PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(key(name))
                        .contentType(CONTENT_TYPE)
                        .overrideConfiguration(own -> own.apiCallTimeout(WRITE_LIMIT))
                        .build();
        ContentStreamProvider content = once(new KnownLengthStream(locked, length));
        named(() ->
                client.putObject(
                        request, RequestBody.fromContentProvider(content, length, CONTENT_TYPE)));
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
        guard.requireOpen();
        named(() -> deleteUntilNothingIsLeft(key(name)));
    }

    /** The last answer of the server is an empty list. So the deletion is confirmed. */
    private boolean deleteUntilNothingIsLeft(String key) {
        for (int round = 0; round < MOST_ROUNDS; round++) {
            List<String> versions = versions(key);
            if (versions.isEmpty()) {
                return true;
            }
            for (String version : versions) {
                client.deleteObject(request -> request.bucket(bucket).key(key).versionId(version));
            }
        }
        throw new ObjectStoreException(StoreFault.OTHER);
    }

    /** With the marks that a deletion leaves. A bucket without versions gives the ID "null". */
    private List<String> versions(String key) {
        ListObjectVersionsResponse page =
                client.listObjectVersions(request -> request.bucket(bucket).prefix(key));
        List<String> versions =
                Stream.concat(
                                page.versions().stream()
                                        .filter(version -> version.key().equals(key))
                                        .map(ObjectVersion::versionId),
                                page.deleteMarkers().stream()
                                        .filter(mark -> mark.key().equals(key))
                                        .map(DeleteMarkerEntry::versionId))
                        .toList();
        if (versions.isEmpty() && Boolean.TRUE.equals(page.isTruncated())) {
            // More follow, so the empty list does not confirm the deletion.
            throw new ObjectStoreException(StoreFault.OTHER);
        }
        return versions;
    }

    @Override
    public List<ObjectName> list(Optional<ObjectName> after, int max) {
        if (max < 1) {
            throw new IllegalArgumentException("a list has at least one name");
        }
        return named(() -> names(after.map(S3ObjectStore::key), max));
    }

    /** Skips a key of another form. Our code never writes one, and no row can name it. */
    private List<ObjectName> names(Optional<String> after, int max) {
        List<ObjectName> names = new ArrayList<>();
        String last = after.orElse(null);
        boolean hasMore = true;
        while (hasMore && names.size() < max) {
            ListObjectsV2Response page = page(last, Math.min(max - names.size(), MOST_NAMES));
            for (S3Object object : page.contents()) {
                if (last != null && object.key().compareTo(last) <= 0) {
                    // The server does not go on, so this loop would never end.
                    throw new ObjectStoreException(StoreFault.OTHER);
                }
                last = object.key();
                nameOf(last).ifPresent(names::add);
            }
            hasMore = Boolean.TRUE.equals(page.isTruncated());
            if (hasMore && page.contents().isEmpty()) {
                // It must not look like the end of the list.
                throw new ObjectStoreException(StoreFault.OTHER);
            }
        }
        return List.copyOf(names);
    }

    private ListObjectsV2Response page(String after, int max) {
        return client.listObjectsV2(
                request -> request.bucket(bucket).prefix(PREFIX).startAfter(after).maxKeys(max));
    }

    private static String key(ObjectName name) {
        return PREFIX + name;
    }

    private static Optional<ObjectName> nameOf(String key) {
        return Optional.of(KEY.matcher(key))
                .filter(form -> form.matches())
                .map(form -> new ObjectName(UUID.fromString(form.group(1))));
    }

    @Override
    public void close() {
        client.close();
    }

    /** All faults, not only those of the library: each text could hold the address. */
    private static <T> T named(Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }
}
