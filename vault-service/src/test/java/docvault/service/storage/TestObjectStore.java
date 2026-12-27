package docvault.service.storage;

import docvault.service.db.TestDatabase;
import docvault.service.ops.BuiltService;
import docvault.service.ops.TestCertificate;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketVersioningStatus;
import software.amazon.awssdk.services.s3.model.S3Object;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/testFixtures/java/dev/codespire/objectstore/S3TestServer.java, licence
// Apache-2.0.
/**
 * SeaweedFS with TLS and the same rights as in deploy/local/compose.yml. A test calls the container
 * itself and no port of this machine, because the client refuses a loopback address. This works
 * where Docker runs on the same Linux machine, as in CI.
 */
public final class TestObjectStore implements AutoCloseable {

    public static final String VAULT = "vault";
    public static final String CONTROL = "control";
    public static final String WITH_VERSIONS = "with-versions";
    public static final String FOR_LISTS = "for-lists";

    /** Exists, but the key of the app has no right for it. */
    public static final String FORBIDDEN = "forbidden";

    /** The key of the app has the rights for it, but it does not exist. */
    public static final String MISSING = "missing";

    /** The certificate of the tests holds only this name. */
    static final String ADDRESS = "https://localhost:8333";

    private static final int PORT = 8333;
    private static final Duration LIMIT = Duration.ofMinutes(2);

    private final StorageKey appKey = newKey("TEST-app");
    private final StorageKey adminKey = newKey("TEST-admin");
    private final TestCertificate certificate = new TestCertificate();
    private final Path ca;
    private final GenericContainer<?> container;
    private final S3Client admin;

    private TestObjectStore() throws IOException, GeneralSecurityException, InterruptedException {
        Map<String, String> files = certificate.start();
        ca = Path.of(files.get("docvault.tls.certificate"));
        String key = Files.readString(Path.of(files.get("docvault.tls.key")));
        container =
                new GenericContainer<>(DockerImageName.parse(TestDatabase.image("seaweedfs")))
                        .withCommand(
                                "server",
                                "-ip.bind=0.0.0.0",
                                "-master.volumeSizeLimitMB=128",
                                "-volume.max=0",
                                "-s3",
                                "-s3.config=/etc/TEST-keys.json",
                                "-s3.cert.file=/etc/TEST-tls.crt",
                                "-s3.key.file=/etc/TEST-tls.key",
                                "-s3.autoCreateBucket=false",
                                "-s3.iam=false",
                                "-s3.port.iceberg=0",
                                "-s3.port.lance=0")
                        .withCopyToContainer(Transferable.of(rights()), "/etc/TEST-keys.json")
                        .withCopyToContainer(
                                Transferable.of(Files.readString(ca)), "/etc/TEST-tls.crt")
                        .withCopyToContainer(Transferable.of(key), "/etc/TEST-tls.key")
                        .withExposedPorts(PORT)
                        .waitingFor(Wait.forListeningPort().withStartupTimeout(LIMIT));
        container.start();
        admin = S3Clients.client(settings(VAULT, adminKey), lookup());
        makeBuckets();
    }

    public static TestObjectStore start() {
        try {
            return new TestObjectStore();
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("The test store did not start", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The test store did not start", e);
        }
    }

    /** The client of the product with the rights of the app. */
    public S3ObjectStore open(String bucket) {
        return open(bucket, appKey);
    }

    /** As in the product: closed for writes until somebody asks for the marker. */
    public S3ObjectStore openUnknown(String bucket) {
        return S3ObjectStore.open(settings(bucket, appKey), lookup());
    }

    /** The guard is closed: the marker in this bucket is not ours. */
    public S3ObjectStore openWrong(String bucket) {
        S3ObjectStore store = openUnknown(bucket);
        store.marked().answered(Optional.of(StoreFault.WRONG_BUCKET));
        return store;
    }

    public S3DeleteList openUnknownList(String bucket) {
        return S3DeleteList.open(settings(bucket, appKey), lookup());
    }

    /** The delete list with the rights of the app. */
    public S3DeleteList openList() {
        return openList(CONTROL);
    }

    public S3DeleteList openList(String bucket) {
        return opened(S3DeleteList.open(settings(bucket, appKey), lookup()));
    }

    S3ObjectStore open(String bucket, StorageKey key) {
        return opened(S3ObjectStore.open(settings(bucket, key), lookup()));
    }

    /** For a test that is not about the marker of the bucket. */
    static S3ObjectStore opened(S3ObjectStore store) {
        store.marked().answered(Optional.empty());
        return store;
    }

    static S3DeleteList opened(S3DeleteList list) {
        list.marked().answered(Optional.empty());
        return list;
    }

    /** Both buckets belong to this installation, as after its first start. */
    public void mark(UUID installation) {
        for (BucketRole role : BucketRole.values()) {
            byte[] marker = new BucketMarker(installation, role).json();
            admin.putObject(
                    request -> request.bucket(role.toString()).key(BucketMarker.KEY),
                    RequestBody.fromBytes(marker));
        }
    }

    /** For planted objects, and to look at what the server really holds. */
    public S3Client admin() {
        return admin;
    }

    StorageKey appKey() {
        return appKey;
    }

    Path ca() {
        return ca;
    }

    /** What the built service needs to use this storage with the rights of the app. */
    public Map<String, String> environment() throws IOException {
        Path secretFile = Files.writeString(ca.resolveSibling("app-secret"), appKey.secret());
        return Map.of(
                BuiltService.STORAGE_ADDRESS,
                host(),
                "DOCVAULT_STORAGE_ENDPOINT",
                "https://" + TestCertificate.STORAGE_HOST + ":" + PORT,
                "DOCVAULT_STORAGE_CA",
                ca.toString(),
                "DOCVAULT_STORAGE_KEY_ID",
                appKey.name(),
                "DOCVAULT_STORAGE_SECRET_FILE",
                secretFile.toString());
    }

    /** The secret half of the key of the app. No log may hold it. */
    public String secret() {
        return appKey.secret();
    }

    /** From now on the storage takes a connection and gives no answer. */
    public void pause() {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
    }

    public void resume() {
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
    }

    /** The keys in the bucket that begin with this text. */
    public List<String> names(String bucket, String prefix) {
        return admin
                .listObjectsV2(request -> request.bucket(bucket).prefix(prefix))
                .contents()
                .stream()
                .map(S3Object::key)
                .toList();
    }

    /** The address of the container in the network of Docker. */
    String host() {
        return container
                .getContainerInfo()
                .getNetworkSettings()
                .getNetworks()
                .values()
                .iterator()
                .next()
                .getIpAddress();
    }

    private StorageSettings settings(String bucket, StorageKey key) {
        return new StorageSettings(ADDRESS, "us-east-1", bucket, Optional.of(ca), key);
    }

    private HostLookup lookup() {
        return only(host());
    }

    /** Each name leads to this address. */
    static HostLookup only(String address) {
        InetAddress found = InetAddress.ofLiteral(address);
        return host -> new InetAddress[] {found};
    }

    @Override
    public void close() {
        admin.close();
        container.stop();
        certificate.stop();
    }

    /** The port is open before the storage takes a file, so the first write waits for it. */
    private void makeBuckets() throws InterruptedException {
        untilItWorks(admin::listBuckets);
        for (String bucket : List.of(VAULT, CONTROL, WITH_VERSIONS, FOR_LISTS, FORBIDDEN)) {
            admin.createBucket(request -> request.bucket(bucket));
        }
        admin.putBucketVersioning(request ->
                request.bucket(WITH_VERSIONS)
                        .versioningConfiguration(
                                versions -> versions.status(BucketVersioningStatus.ENABLED)));
        untilItWorks(() ->
                admin.putObject(
                        request -> request.bucket(VAULT).key("TEST-ready"),
                        RequestBody.fromString("TEST-ready")));
        // A bucket with an object does not look like a new one.
        admin.deleteObject(request -> request.bucket(VAULT).key("TEST-ready"));
    }

    private void untilItWorks(Runnable call) throws InterruptedException {
        Instant end = Instant.now().plus(LIMIT);
        while (true) {
            try {
                call.run();
                return;
            } catch (SdkException e) {
                if (Instant.now().isAfter(end)) {
                    throw new IllegalStateException(container.getLogs(), e);
                }
                Thread.sleep(Duration.ofMillis(500));
            }
        }
    }

    private static StorageKey newKey(String name) {
        return new StorageKey(name, "TEST-" + UUID.randomUUID());
    }

    private String rights() {
        String actions =
                List.of(VAULT, CONTROL, WITH_VERSIONS, FOR_LISTS, MISSING).stream()
                        .map("\"Read:%1$s\", \"Write:%1$s\", \"List:%1$s\""::formatted)
                        .reduce((one, two) -> one + ", " + two)
                        .orElseThrow();
        return "{\"identities\": [%s, %s]}"
                .formatted(identity(adminKey, "\"Admin\""), identity(appKey, actions));
    }

    private static String identity(StorageKey key, String actions) {
        return """
        {"name": "%1$s", "credentials": [{"accessKey": "%1$s", "secretKey": "%2$s"}],
         "actions": [%3$s]}
        """
                .formatted(key.name(), key.secret(), actions);
    }
}
