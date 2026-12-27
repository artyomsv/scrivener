package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.TestUploads.Rows;
import docvault.service.log.LogLines;
import docvault.service.storage.ObjectName;
import docvault.service.storage.S3DeleteList;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.TestObjectStore;
import io.vertx.core.json.JsonObject;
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

    /** An answer of S3 that is no list of versions says nothing about the file. */
    @Test
    void theRowStaysWhenTheBucketIsClosedOrMissing() {
        try (TestDeletions test = new TestDeletions();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore store = server.open(TestObjectStore.VAULT);
                S3ObjectStore closed = server.open(TestObjectStore.FORBIDDEN);
                S3ObjectStore missing = server.open(TestObjectStore.MISSING);
                S3DeleteList list = server.openList()) {
            String user = test.users.add();
            Rows upload = test.upload(user, 1);
            test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());

            assertEquals("access_denied", faultOfARound(test, closed, list));
            assertEquals("no_such_bucket", faultOfARound(test, missing, list));
            assertEquals(List.of("LISTED RUNNING"), test.states(user));
            assertEquals("0 0 0 1 1", test.counts(user));

            test.run(test.rows, test.files, store, list).round();
            assertEquals(List.of("LISTED DONE"), test.states(user));
            assertEquals("0 0 0 0 0", test.counts(user));
        }
    }

    /** The wrong bucket has no version of the file, and this must not count as its deletion. */
    @Test
    void theRowStaysWhileTheGuardIsClosed() {
        try (TestDeletions test = new TestDeletions();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore wrong = server.openWrong(TestObjectStore.FOR_LISTS);
                S3ObjectStore store = server.open(TestObjectStore.VAULT);
                S3DeleteList list = server.openList()) {
            String user = test.users.add();
            Rows upload = test.upload(user, 1);
            store.put(upload.name(), FILE.length, new ByteArrayInputStream(FILE));
            test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());

            assertEquals("wrong_bucket", faultOfARound(test, wrong, list));

            assertEquals(List.of("LISTED RUNNING"), test.states(user));
            assertEquals("0 0 0 1 1", test.counts(user));
            assertEquals(1, server.names(TestObjectStore.VAULT, "o/").size());
            assertEquals(1, server.names(TestObjectStore.CONTROL, "deleted/").size());

            test.run(test.rows, test.files, store, list).round();
            assertEquals(List.of("LISTED DONE"), test.states(user));
            assertEquals(List.of(), server.names(TestObjectStore.VAULT, "o/"));
        }
    }

    /** Each task gets on as far as it can, so only the entries in the list are missing. */
    @Test
    void allTasksWaitForAMissingListAndThenEnd() {
        try (TestDeletions test = new TestDeletions();
                TestObjectStore server = TestObjectStore.start();
                S3ObjectStore store = server.open(TestObjectStore.VAULT);
                S3DeleteList missing = server.openList(TestObjectStore.MISSING);
                S3DeleteList list = server.openList()) {
            String user = test.users.add();
            for (int task = 0; task < 2; task++) {
                Rows upload = test.upload(user, 1);
                test.plan(user, DeletionTarget.UPLOAD, upload.upload().value());
            }
            assertEquals("no_such_bucket", faultOfARound(test, store, missing));
            assertEquals(List.of("OBJECTS RUNNING", "OBJECTS RUNNING"), test.states(user));

            test.run(test.rows, test.files, store, list).round();
            assertEquals(List.of("LISTED DONE", "LISTED DONE"), test.states(user));
            assertEquals(2, server.names(TestObjectStore.CONTROL, "deleted/").size());
        }
    }

    /** The round ends with one line in the log. */
    private static String faultOfARound(
            TestDeletions test, S3ObjectStore store, S3DeleteList list) {
        List<JsonObject> lines =
                LogLines.of(() -> test.run(test.rows, test.files, store, list).round());
        assertEquals(1, lines.size(), lines::toString);
        return lines.getFirst().getString("failureCode");
    }

    private static int versions(TestObjectStore server, ObjectName name) {
        ListObjectVersionsResponse all =
                server.admin()
                        .listObjectVersions(request ->
                                request.bucket(TestObjectStore.WITH_VERSIONS).prefix("o/" + name));
        return all.versions().size() + all.deleteMarkers().size();
    }
}
