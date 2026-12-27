package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** The marker in the real storage, and the guard in front of each call that changes something. */
@Covers("NFR-55")
class S3MarkedBucketTest {

    private static final UUID INSTALLATION = UUID.randomUUID();
    private static final BucketMarker OWN = new BucketMarker(INSTALLATION, BucketRole.VAULT);
    private static final ObjectName NAME = new ObjectName(UUID.randomUUID());
    private static final String ENTRY = "deleted/1970-01-01/" + NAME + ".json";
    private static final byte[] FILE = {1};

    private static TestObjectStore server;

    @BeforeAll
    static void start() {
        server = TestObjectStore.start();
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    /** SeaweedFS must know the condition. Else the faster instance would lose its marker. */
    @Test
    void theFirstMarkerStays() {
        BucketMarker later = new BucketMarker(UUID.randomUUID(), BucketRole.VAULT);
        try (S3ObjectStore store = server.openUnknown(TestObjectStore.VAULT)) {
            MarkedBucket bucket = store.marked();
            assertEquals(FoundMarker.Answer.MISSING, bucket.marker().to(OWN));

            bucket.writeFirst(OWN);
            assertEquals(FoundMarker.Answer.OURS, bucket.marker().to(OWN));
            assertTrue(bucket.isUnused(), "a new bucket with only our marker");

            bucket.writeFirst(later);
            assertEquals(FoundMarker.Answer.OURS, bucket.marker().to(OWN));

            bucket.write(later);
            assertEquals(FoundMarker.Answer.FOREIGN, bucket.marker().to(OWN));
            assertEquals(FoundMarker.Answer.OURS, bucket.marker().to(later));
        } finally {
            delete(TestObjectStore.VAULT, BucketMarker.KEY);
        }
    }

    /** The bucket keeps each version, as the one of the product can. */
    @Test
    void anOldVersionOrADeleteMarkCounts() {
        String bucket = TestObjectStore.WITH_VERSIONS;
        try (S3ObjectStore store = server.openUnknown(bucket)) {
            assertTrue(store.marked().isUnused());
            assertEquals(0, store.marked().countFiles());

            store.marked().writeFirst(OWN);
            assertTrue(store.marked().isUnused());
            store.marked().write(OWN);
            assertFalse(store.marked().isUnused(), "somebody replaced the marker before");
            deleteVersions(bucket, BucketMarker.KEY);
            assertTrue(store.marked().isUnused());

            put(bucket, "o/" + NAME);
            assertFalse(store.marked().isUnused());
            assertEquals(1, store.marked().countFiles());

            delete(bucket, "o/" + NAME);
            assertEquals(0, store.marked().countFiles());
            assertFalse(store.marked().isUnused(), "the file is only behind a delete mark");
        }
    }

    /**
     * S3 says so when two instances write in the same moment. The next question finds the marker.
     */
    @ParameterizedTest
    @ValueSource(ints = {409, 412})
    void anInstanceThatWasFasterIsNoFault(int status) {
        refusing(status).writeFirst(OWN);

        assertFault(StoreFault.OTHER, () -> refusing(status).write(OWN));
        assertFault(StoreFault.OTHER, () -> refusing(500).writeFirst(OWN));
    }

    private static MarkedBucket refusing(int status) {
        return new S3MarkedBucket(
                new Refusing(status), TestObjectStore.VAULT, BucketRole.VAULT, new BucketGuard());
    }

    /** Refuses each write with this status. */
    private record Refusing(int status) implements S3Client {

        @Override
        public PutObjectResponse putObject(PutObjectRequest request, RequestBody body) {
            throw S3Exception.builder().statusCode(status).message("TEST-fault").build();
        }

        @Override
        public String serviceName() {
            return SERVICE_NAME;
        }

        @Override
        public void close() {}
    }

    /** The backup job can run before the first start of the service. */
    @Test
    void theNotesOfTheBackupDoNotCount() {
        try (S3DeleteList list = server.openUnknownList(TestObjectStore.CONTROL);
                S3ObjectStore files = server.openUnknown(TestObjectStore.FOR_LISTS)) {
            put(TestObjectStore.CONTROL, "ops/backup-status.json");
            assertTrue(list.marked().isUnused());
            put(TestObjectStore.CONTROL, "deleted/TEST-entry");
            assertFalse(list.marked().isUnused());
            assertEquals(1, list.marked().countFiles());
            for (FileSign sign : FileSign.values()) {
                assertEquals(
                        sign.belongsTo(BucketRole.CONTROL), list.marked().holds(sign), sign::name);
            }

            put(TestObjectStore.FOR_LISTS, "ops/backup-status.json");
            assertFalse(files.marked().isUnused(), "the backup job writes no note into vault");
        } finally {
            delete(TestObjectStore.CONTROL, "ops/backup-status.json");
            delete(TestObjectStore.CONTROL, "deleted/TEST-entry");
            delete(TestObjectStore.FOR_LISTS, "ops/backup-status.json");
        }
    }

    @Test
    void aFaultOfS3IsNoAnswerAboutTheMarker() {
        try (S3ObjectStore closed = server.openUnknown(TestObjectStore.FORBIDDEN);
                S3ObjectStore missing = server.openUnknown(TestObjectStore.MISSING)) {
            assertFault(StoreFault.ACCESS_DENIED, closed.marked()::marker);
            assertFault(StoreFault.ACCESS_DENIED, closed.marked()::requireVersions);
            assertFault(StoreFault.NO_SUCH_BUCKET, missing.marked()::marker);
        }
    }

    /** Before the first answer, and after a wrong one, no call reaches the bucket. */
    @Test
    void aClosedGuardStopsEachChange() {
        try (S3ObjectStore store = server.openUnknown(TestObjectStore.VAULT);
                S3DeleteList list = server.openUnknownList(TestObjectStore.CONTROL)) {
            put(TestObjectStore.VAULT, "o/" + NAME);
            put(TestObjectStore.CONTROL, ENTRY);
            assertEachChangeHasTheFault(StoreFault.UNREACHABLE, store, list);

            store.marked().answered(Optional.of(StoreFault.WRONG_BUCKET));
            list.marked().answered(Optional.of(StoreFault.WRONG_BUCKET));
            assertEachChangeHasTheFault(StoreFault.WRONG_BUCKET, store, list);
            assertEquals(List.of("o/" + NAME), server.names(TestObjectStore.VAULT, "o/"));
            assertEquals(List.of(ENTRY), server.names(TestObjectStore.CONTROL, "deleted/"));

            assertFault(StoreFault.WRONG_BUCKET, store::requireOpen);

            store.marked().answered(Optional.empty());
            store.requireOpen();
            store.deleteAllVersions(NAME);
            assertEquals(List.of(), server.names(TestObjectStore.VAULT, "o/"));
            list.marked().answered(Optional.empty());
            list.delete(new DeleteListFile(LocalDate.EPOCH, NAME.value()));
            assertEquals(List.of(), server.names(TestObjectStore.CONTROL, "deleted/"));
        }
    }

    private static void assertEachChangeHasTheFault(
            StoreFault fault, S3ObjectStore store, S3DeleteList list) {
        ObjectName other = new ObjectName(UUID.randomUUID());
        DeleteListFile entry = new DeleteListFile(LocalDate.EPOCH, NAME.value());
        assertAll(
                () ->
                        assertFault(
                                fault,
                                () -> store.put(other, FILE.length, new ByteArrayInputStream(FILE)),
                                "put"),
                () -> assertFault(fault, () -> store.deleteAllVersions(NAME), "deleteAllVersions"),
                () ->
                        assertFault(
                                fault,
                                () -> list.add(LocalDate.EPOCH, other.value(), FILE),
                                "delete list"),
                () -> assertFault(fault, () -> list.delete(entry), "old entry of the delete list"));
    }

    private static void assertFault(StoreFault fault, Executable call) {
        assertFault(fault, call, "");
    }

    private static void assertFault(StoreFault fault, Executable call, String name) {
        assertEquals(fault, assertThrows(ObjectStoreException.class, call, name).fault(), name);
    }

    private static void put(String bucket, String key) {
        server.admin()
                .putObject(request -> request.bucket(bucket).key(key), RequestBody.fromBytes(FILE));
    }

    private static void deleteVersions(String bucket, String key) {
        server.admin()
                .listObjectVersions(request -> request.bucket(bucket).prefix(key))
                .versions()
                .forEach(version ->
                        server.admin()
                                .deleteObject(request ->
                                        request.bucket(bucket)
                                                .key(key)
                                                .versionId(version.versionId())));
    }

    private static void delete(String bucket, String key) {
        server.admin().deleteObject(request -> request.bucket(bucket).key(key));
    }
}
