package docvault.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/** The delete list in S3. The settings name the bucket "control". */
public final class S3DeleteList implements DeleteList, AutoCloseable {

    /** Of each key of the list (docs/spec/02, section 12.1). */
    private static final String PREFIX = BucketRole.CONTROL.prefix();

    private static final Pattern KEY =
            Pattern.compile(
                    PREFIX
                            + "([0-9]{4}-[0-9]{2}-[0-9]{2})"
                            + "/([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})\\.json");

    private static final String CONTENT_TYPE = "application/octet-stream";

    /** An entry has less than 300 bytes. */
    private static final long MOST_BYTES = 4_096;

    private final S3Client client;
    private final String bucket;
    private final BucketGuard guard = new BucketGuard();
    private final S3Keys keys;

    /** A test gives a client whose requests it sees. */
    S3DeleteList(S3Client client, String bucket) {
        this.client = client;
        this.bucket = bucket;
        this.keys = new S3Keys(client, bucket, PREFIX, guard);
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
        PutObjectRequest request =
                PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(key(new DeleteListFile(day, name)))
                        .contentType(CONTENT_TYPE)
                        .build();
        S3ObjectStore.named(() -> keys.put(request, RequestBody.fromBytes(entry)));
    }

    @Override
    public Optional<byte[]> read(LocalDate day, UUID name) {
        GetObjectRequest request =
                GetObjectRequest.builder()
                        .bucket(bucket)
                        .key(key(new DeleteListFile(day, name)))
                        .build();
        try (InputStream entry = OpenedObject.of(client.getObject(request), MOST_BYTES)) {
            return Optional.of(entry.readAllBytes());
        } catch (IOException | RuntimeException e) {
            ObjectStoreException fault = StoreFaults.named(e);
            if (fault.fault() == StoreFault.NO_SUCH_OBJECT) {
                return Optional.empty();
            }
            throw fault;
        }
    }

    @Override
    public List<DeleteListFile> before(LocalDate day, Optional<DeleteListFile> after, int max) {
        return S3ObjectStore.named(() ->
                keys.list(
                        after.map(S3DeleteList::key),
                        max,
                        key -> fileOf(key).filter(file -> file.day().isBefore(day))));
    }

    @Override
    public DeleteListNames names(int max) {
        AtomicInteger others = new AtomicInteger();
        List<DeleteListFile> files =
                S3ObjectStore.named(() ->
                        keys.list(
                                Optional.empty(),
                                max,
                                key -> {
                                    Optional<DeleteListFile> file = fileOf(key);
                                    if (file.isEmpty()) {
                                        others.incrementAndGet();
                                    }
                                    return file;
                                }));
        return new DeleteListNames(files, others.get());
    }

    @Override
    public void delete(DeleteListFile file) {
        S3ObjectStore.named(() -> {
            keys.deleteAllVersions(key(file));
            return file;
        });
    }

    private static String key(DeleteListFile file) {
        return PREFIX + file.day() + "/" + file.name() + ".json";
    }

    /** Skips a key of another form, also one whose day is in no calendar. */
    private static Optional<DeleteListFile> fileOf(String key) {
        Matcher form = KEY.matcher(key);
        if (!form.matches()) {
            return Optional.empty();
        }
        try {
            LocalDate day = LocalDate.parse(form.group(1));
            return Optional.of(new DeleteListFile(day, UUID.fromString(form.group(2))));
        } catch (DateTimeParseException e) {
            return Optional.empty();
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
