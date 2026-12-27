package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.ObjectName;
import docvault.service.storage.S3DeleteList;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.TestObjectStore;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;

/** The daily work with the real storage, in a bucket that keeps each version. */
@Covers({"NFR-55", "NFR-58"})
class ObjectPurgeStorageTest {

    private static final byte[] FILE = {1};

    @Test
    void whenS3IsBackNoVersionIsLeft() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        UUID entry = UUID.randomUUID();
        try (TestPurge test = new TestPurge();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore store = server.open(TestObjectStore.WITH_VERSIONS);
                S3DeleteList list = server.openList()) {
            String user = test.users.add();
            Rows gone = test.unfinished(user, 61);
            Rows stays = test.marked(user, 1_000);
            for (Rows upload : List.of(gone, gone, stays)) {
                store.put(upload.name(), FILE.length, new ByteArrayInputStream(FILE));
            }
            list.add(LocalDate.EPOCH, entry, FILE);
            list.add(today, entry, FILE);
            assertEquals(2, versions(server, gone.name()));
            ObjectPurge purge = test.purge(store, list, () -> true);

            server.pause();
            assertEquals(ObjectPurge.PAUSE_AFTER_A_FAULT, purge.round());
            assertEquals(List.of("DELETE_PENDING"), test.state(user, gone));

            server.resume();
            assertEquals(ObjectPurge.DAY, purge.round());
            assertEquals(List.of(), test.state(user, gone));
            assertEquals(0, versions(server, gone.name()));
            assertEquals(List.of("DELETE_PENDING"), test.state(user, stays));
            assertEquals(1, versions(server, stays.name()));
            assertEquals(
                    List.of("deleted/" + today + "/" + entry + ".json"),
                    server.names(TestObjectStore.CONTROL, ""));
        }
    }

    /**
     * A wrong bucket does not hold the file, and "not there" counts as deleted. So only the guard
     * keeps the row. It is closed until the marker of the bucket was right.
     */
    @Test
    void inABucketThatIsNotOursNothingGoes() {
        UUID entry = UUID.randomUUID();
        String key = "deleted/" + LocalDate.EPOCH + "/" + entry + ".json";
        try (TestPurge test = new TestPurge();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore wrong = server.openWrong(TestObjectStore.VAULT);
                S3DeleteList wrongList = server.openUnknownList(TestObjectStore.CONTROL);
                S3ObjectStore store = server.open(TestObjectStore.VAULT);
                S3DeleteList list = server.openList()) {
            String user = test.users.add();
            Rows marked = test.marked(user, 0);
            Rows write = test.unfinished(user, 61);
            list.add(LocalDate.EPOCH, entry, FILE);

            assertEquals(
                    ObjectPurge.PAUSE_AFTER_A_FAULT,
                    test.purge(wrong, wrongList, () -> true).round());
            assertEquals(List.of("DELETE_PENDING"), test.state(user, marked));
            assertEquals(List.of("DELETE_PENDING"), test.state(user, write));
            assertEquals(List.of(key), server.names(TestObjectStore.CONTROL, ""));

            assertEquals(ObjectPurge.DAY, test.purge(store, list, () -> true).round());
            assertEquals(List.of(), test.state(user, marked));
            assertEquals(List.of(), test.state(user, write));
            assertEquals(List.of(), server.names(TestObjectStore.CONTROL, ""));
        }
    }

    private static int versions(TestObjectStore server, ObjectName name) {
        ListObjectVersionsResponse all =
                server.admin()
                        .listObjectVersions(request ->
                                request.bucket(TestObjectStore.WITH_VERSIONS).prefix("o/" + name));
        return all.versions().size() + all.deleteMarkers().size();
    }
}
