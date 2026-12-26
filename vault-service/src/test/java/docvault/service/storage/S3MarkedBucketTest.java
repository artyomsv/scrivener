package docvault.service.storage;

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
import software.amazon.awssdk.core.sync.RequestBody;

/** The marker in the real storage, and the guard in front of each call that changes something. */
@Covers("NFR-55")
class S3MarkedBucketTest {

    private static final UUID INSTALLATION = UUID.randomUUID();
    private static final BucketMarker OWN = new BucketMarker(INSTALLATION, BucketRole.VAULT);
    private static final ObjectName NAME = new ObjectName(UUID.randomUUID());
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
            assertEquals(FoundMarker.State.MISSING, bucket.marker().state(OWN));

            bucket.writeFirst(OWN);
            assertEquals(FoundMarker.State.OURS, bucket.marker().state(OWN));
            assertTrue(bucket.isUnused(), "a new bucket with only our marker");

            bucket.writeFirst(later);
            assertEquals(FoundMarker.State.OURS, bucket.marker().state(OWN));

            bucket.write(later);
            assertEquals(FoundMarker.State.FOREIGN, bucket.marker().state(OWN));
            assertEquals(FoundMarker.State.OURS, bucket.marker().state(later));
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

            put(bucket, "o/" + NAME);
            assertFalse(store.marked().isUnused());
            assertEquals(1, store.marked().countFiles());

            delete(bucket, "o/" + NAME);
            assertEquals(0, store.marked().countFiles());
            assertFalse(store.marked().isUnused(), "the file is only behind a delete mark");
        }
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
            assertEachChangeHasTheFault(StoreFault.UNREACHABLE, store, list);

            store.marked().answered(Optional.of(StoreFault.WRONG_BUCKET));
            list.marked().answered(Optional.of(StoreFault.WRONG_BUCKET));
            assertEachChangeHasTheFault(StoreFault.WRONG_BUCKET, store, list);
            assertEquals(List.of("o/" + NAME), server.names(TestObjectStore.VAULT, "o/"));
            assertEquals(List.of(), server.names(TestObjectStore.CONTROL, "deleted/"));

            store.marked().answered(Optional.empty());
            store.deleteAllVersions(NAME);
            assertEquals(List.of(), server.names(TestObjectStore.VAULT, "o/"));
        }
    }

    private static void assertEachChangeHasTheFault(
            StoreFault fault, S3ObjectStore store, S3DeleteList list) {
        ObjectName other = new ObjectName(UUID.randomUUID());
        assertFault(fault, () -> store.put(other, FILE.length, new ByteArrayInputStream(FILE)));
        assertFault(fault, () -> store.deleteAllVersions(NAME));
        assertFault(fault, () -> list.add(LocalDate.EPOCH, NAME.value(), FILE));
    }

    private static void assertFault(StoreFault fault, Executable call) {
        assertEquals(fault, assertThrows(ObjectStoreException.class, call).fault());
    }

    private static void put(String bucket, String key) {
        server.admin()
                .putObject(request -> request.bucket(bucket).key(key), RequestBody.fromBytes(FILE));
    }

    private static void delete(String bucket, String key) {
        server.admin().deleteObject(request -> request.bucket(bucket).key(key));
    }
}
