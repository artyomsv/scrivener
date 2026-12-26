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

    /** Part 02, section 12.1. The backup job reads this form. */
    private static final String KEY = "deleted/%s/%s.json";

    private static final String CONTENT_TYPE = "application/octet-stream";

    private final S3Client client;
    private final String bucket;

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

    @Override
    public void add(LocalDate day, UUID name, byte[] entry) {
        PutObjectRequest request =
                PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(KEY.formatted(day, name))
                        .contentType(CONTENT_TYPE)
                        .build();
        try {
            client.putObject(request, RequestBody.fromBytes(entry));
        } catch (RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
