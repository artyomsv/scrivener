package docvault.service.storage;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.UUID;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/** The delete list in S3. The settings name the bucket "control". */
public final class S3DeleteList implements DeleteList, AutoCloseable {

    /** Of each key of the list (docs/spec/02, section 12.1). */
    private static final String PREFIX = BucketRole.CONTROL.prefix();

    private static final String CONTENT_TYPE = "application/octet-stream";

    private final S3Client client;
    private final String bucket;
    private final BucketGuard guard = new BucketGuard();

    private S3DeleteList(S3Client client, String bucket) {
        this.client = client;
        this.bucket = bucket;
    }

    /** Sends nothing. The first call shows if the address and the key are right. */
    public static S3DeleteList open(StorageSettings settings) {
        return open(settings, HostLookup.SYSTEM);
    }

    static S3DeleteList open(StorageSettings settings, HostLookup lookup) {
        try {
            return new S3DeleteList(S3Clients.client(settings, lookup), settings.bucket());
        } catch (IOException | GeneralSecurityException e) {
            // Only the file of the CA can fail here. The text of the fault can hold its path.
            throw new ObjectStoreException(StoreFault.TLS);
        } catch (RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }

    /** The backup job reads this form of the name (docs/spec/02, section 12.1). */
    @Override
    public void add(LocalDate day, UUID name, byte[] entry) {
        guard.requireOpen();
        PutObjectRequest request =
                PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(PREFIX + "%s/%s.json".formatted(day, name))
                        .contentType(CONTENT_TYPE)
                        .build();
        try {
            client.putObject(request, RequestBody.fromBytes(entry));
        } catch (RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }

    /** Its answers open and close this list for writes. */
    MarkedBucket marked() {
        return new S3MarkedBucket(client, bucket, BucketRole.CONTROL, guard);
    }

    @Override
    public void close() {
        client.close();
    }
}
