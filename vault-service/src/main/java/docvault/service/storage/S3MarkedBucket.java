package docvault.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteMarkerEntry;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ObjectVersion;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/** The marker in a real bucket, with the client of the store that uses this bucket. */
record S3MarkedBucket(S3Client client, String bucket, BucketRole role, BucketGuard guard)
        implements MarkedBucket {

    /** A marker is much shorter. */
    private static final long MOST_BYTES = 1000;

    /** More pages are more than some notes of a backup job. */
    private static final int MOST_PAGES = 100;

    /** The backup job and the request for a backup. They can come before the first start. */
    private static final String NOTES = "ops/";

    /** The answers of S3 when another marker was faster. */
    private static final int PRECONDITION_FAILED = 412;

    private static final int CONFLICT = 409;

    @Override
    public FoundMarker marker() {
        try (InputStream text =
                OpenedObject.of(
                        client.getObject(request -> request.bucket(bucket).key(BucketMarker.KEY)),
                        MOST_BYTES)) {
            return FoundMarker.of(text.readAllBytes());
        } catch (IOException | RuntimeException e) {
            ObjectStoreException named = StoreFaults.named(e);
            return switch (named.fault()) {
                case NO_SUCH_OBJECT -> FoundMarker.NOTHING;
                case TOO_LARGE -> new FoundMarker(true, Optional.empty());
                default -> throw named;
            };
        }
    }

    @Override
    public boolean isUnused() {
        return named(this::holdsNothing);
    }

    private boolean holdsNothing() {
        int pages = 0;
        long markers = 0;
        for (ListObjectVersionsResponse page :
                client.listObjectVersionsPaginator(request -> request.bucket(bucket))) {
            pages++;
            if (pages > MOST_PAGES
                    || page.deleteMarkers().stream()
                            .map(DeleteMarkerEntry::key)
                            .anyMatch(key -> !isNote(key))
                    || page.versions().stream()
                            .map(ObjectVersion::key)
                            .anyMatch(key -> !isNote(key) && !key.equals(BucketMarker.KEY))) {
                return false;
            }
            markers +=
                    page.versions().stream()
                            .filter(version -> version.key().equals(BucketMarker.KEY))
                            .count();
        }
        return markers <= 1;
    }

    private boolean isNote(String key) {
        return role == BucketRole.CONTROL && key.startsWith(NOTES);
    }

    @Override
    public void writeFirst(BucketMarker marker) {
        try {
            put(marker, request -> request.ifNoneMatch("*"));
        } catch (AwsServiceException e) {
            if (e.statusCode() != PRECONDITION_FAILED && e.statusCode() != CONFLICT) {
                throw StoreFaults.named(e);
            }
        } catch (RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }

    @Override
    public void write(BucketMarker marker) {
        named(() -> put(marker, request -> {}));
    }

    private boolean put(BucketMarker marker, Consumer<PutObjectRequest.Builder> condition) {
        PutObjectRequest.Builder request =
                PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(BucketMarker.KEY)
                        .contentType("application/json");
        condition.accept(request);
        client.putObject(request.build(), RequestBody.fromBytes(marker.json()));
        return true;
    }

    @Override
    public void requireVersions() {
        named(() ->
                client.listObjectVersions(
                        request -> request.bucket(bucket).prefix(role.prefix()).maxKeys(1)));
    }

    @Override
    public boolean holds(FileSign sign) {
        return named(() ->
                !client.listObjectsV2(
                                request -> request.bucket(bucket).prefix(sign.prefix()).maxKeys(1))
                        .contents()
                        .isEmpty());
    }

    @Override
    public long countFiles() {
        return named(() -> {
            long count = 0;
            for (ListObjectsV2Response page :
                    client.listObjectsV2Paginator(
                            request -> request.bucket(bucket).prefix(role.prefix()))) {
                count += page.contents().size();
            }
            return count;
        });
    }

    @Override
    public void answered(Optional<StoreFault> fault) {
        guard.answered(fault);
    }

    private static <T> T named(Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }
}
