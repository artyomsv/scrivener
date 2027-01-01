package docvault.service.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteMarkerEntry;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ObjectVersion;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Object;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/ObjectStore.java, licence Apache-2.0.
/**
 * The keys of one bucket that begin with the same text. Each change goes through here and asks the
 * guard of the bucket, so no caller can forget it (T-ARC-43). The caller gives each fault its name.
 */
final class S3Keys {

    /** S3 gives not more names in one answer. */
    private static final int MOST_NAMES = 1_000;

    /**
     * Each round deletes up to {@link #MOST_NAMES} versions. More rounds mean that it never ends.
     */
    private static final int MOST_ROUNDS = 100;

    private final S3Client client;
    private final String bucket;
    private final String prefix;
    private final BucketGuard guard;

    S3Keys(S3Client client, String bucket, String prefix, BucketGuard guard) {
        this.client = client;
        this.bucket = bucket;
        this.prefix = prefix;
        this.guard = guard;
    }

    PutObjectResponse put(PutObjectRequest request, RequestBody content) {
        guard.requireOpen();
        return client.putObject(request, content);
    }

    /**
     * The next keys in the order of their text, not more than max. An empty list is the end.
     *
     * @param read gives nothing for a key that does not count, for example one of another form
     */
    <T> List<T> list(Optional<String> after, int max, Function<String, Optional<T>> read) {
        List<T> names = new ArrayList<>();
        String last = after.orElse(null);
        boolean hasMore = true;
        while (hasMore && names.size() < max) {
            ListObjectsV2Response page = page(last, Math.min(max - names.size(), MOST_NAMES));
            for (S3Object object : page.contents()) {
                last = object.key();
                read.apply(last).ifPresent(names::add);
            }
            hasMore = Boolean.TRUE.equals(page.isTruncated());
        }
        return List.copyOf(names);
    }

    /**
     * Gives each page to the reader until it says false. The guard is asked before each page. A
     * fault of S3 gets its name here, so a fault of the reader keeps its own class.
     *
     * @param size the most keys of one page
     */
    void visit(int size, Predicate<List<S3Object>> reader) {
        String last = null;
        boolean hasMore = true;
        while (hasMore) {
            guard.requireOpen();
            String after = last;
            ListObjectsV2Response page = S3ObjectStore.named(() -> page(after, size));
            hasMore = reader.test(page.contents()) && Boolean.TRUE.equals(page.isTruncated());
            last = page.contents().isEmpty() ? last : page.contents().getLast().key();
        }
    }

    private ListObjectsV2Response page(String after, int max) {
        ListObjectsV2Response page =
                client.listObjectsV2(request ->
                        request.bucket(bucket).prefix(prefix).startAfter(after).maxKeys(max));
        requireProgress(page, after);
        return page;
    }

    /** A server that does not go on would make an endless loop or a list that is too short. */
    private static void requireProgress(ListObjectsV2Response page, String after) {
        String last = after;
        for (S3Object object : page.contents()) {
            if (last != null && object.key().compareTo(last) <= 0) {
                throw new ObjectStoreException(StoreFault.OTHER);
            }
            last = object.key();
        }
        if (Boolean.TRUE.equals(page.isTruncated()) && page.contents().isEmpty()) {
            // It must not look like the end of the list.
            throw new ObjectStoreException(StoreFault.OTHER);
        }
    }

    /** The last answer of the server is an empty list. So the deletion is confirmed. */
    void deleteAllVersions(String key) {
        guard.requireOpen();
        for (int round = 0; round < MOST_ROUNDS; round++) {
            List<String> versions = versions(key);
            if (versions.isEmpty()) {
                return;
            }
            for (String version : versions) {
                client.deleteObject(request -> request.bucket(bucket).key(key).versionId(version));
                return;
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
}
