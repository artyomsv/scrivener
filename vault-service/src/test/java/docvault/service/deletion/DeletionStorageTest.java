package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.storage.ObjectName;
import docvault.service.storage.S3DeleteList;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.TestObjectStore;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;

/** The whole way with the real storage, in a bucket that keeps each version. */
@Covers({"NFR-54", "NFR-55"})
class DeletionStorageTest {

    private static final byte[] FILE = {1};

    @Test
    void noVersionIsLeft() {
        try (TestDeletions test = new TestDeletions();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore store = server.open(TestObjectStore.WITH_VERSIONS);
                S3DeleteList list = server.openList()) {
            String user = test.users.add();
            Rows gone = test.upload(user, 1);
            Rows stays = test.upload(user, 1);
            for (Rows upload : List.of(gone, gone, stays)) {
                store.put(upload.name(), FILE.length, new ByteArrayInputStream(FILE));
            }
            assertEquals(2, versions(server, gone.name()));
            test.plan(user, DeletionTarget.UPLOAD, gone.upload().value());

            test.run(test.rows, test.files, store, list).round();

            assertEquals(List.of("LISTED DONE"), test.states(user));
            assertEquals("1 1 4 1 0", test.counts(user));
            assertEquals(0, versions(server, gone.name()));
            assertEquals(1, versions(server, stays.name()));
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
