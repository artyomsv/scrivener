package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.deletion.TestAccounts.Kind;
import docvault.service.deletion.dao.AccountStepDao;
import docvault.service.storage.DeleteList;
import docvault.service.storage.ObjectName;
import docvault.service.storage.ObjectStore;
import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.S3DeleteList;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.StoreFault;
import docvault.service.storage.TestObjectStore;
import docvault.service.vault.TestVaultClosing;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.DeleteMarkerEntry;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;
import software.amazon.awssdk.services.s3.model.ObjectVersion;

/** The deletion of an account with the real storage and the guards of its two buckets. */
@Covers({"FR-16", "NFR-55"})
class AccountStorageTest {

    private static final byte[] FILE = {1};

    private static final Kind PAGE = new Kind("PAGE_IMAGE", "page_set", "STORED", true, null);

    private static TestObjectStore server;

    private final TestAccounts accounts = new TestAccounts();
    private final String user = accounts.users.add();

    @BeforeAll
    static void start() {
        server = TestObjectStore.start();
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    @AfterEach
    void close() {
        accounts.close();
    }

    /** One file has two versions, and one has a delete mark on its version. */
    @Test
    void noVersionIsLeftAndThoseOfAnotherUserStay() {
        String other = accounts.users.add();
        ObjectName twice = accounts.addFile(user, PAGE).name();
        ObjectName marked = accounts.addFile(user, PAGE).name();
        ObjectName stays = accounts.addFile(other, PAGE).name();
        try (S3ObjectStore store = server.open(TestObjectStore.WITH_VERSIONS);
                S3DeleteList list = server.openList()) {
            put(store, twice, twice, marked, stays, stays);
            server.admin()
                    .deleteObject(request ->
                            request.bucket(TestObjectStore.WITH_VERSIONS).key("o/" + marked));
            List<String> before = versions(stays);
            assertEquals(
                    List.of(2, 2, 2),
                    List.of(versions(twice).size(), versions(marked).size(), before.size()));
            accounts.start(user, "KEYS", "RUNNING");

            run(store, list);

            assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
            assertEquals(List.of(), versions(twice));
            assertEquals(List.of(), versions(marked));
            assertEquals(before, versions(stays));
            assertEquals(1, entries());
        }
    }

    /** The wrong bucket has no version of the file, and this must not count as its deletion. */
    @Test
    void theFileAndTheVaultStayWhileTheGuardOfTheFilesIsClosed() {
        ObjectName name = accounts.addFile(user, PAGE).name();
        try (S3ObjectStore wrong = server.openWrong(TestObjectStore.FOR_LISTS);
                S3ObjectStore store = server.open(TestObjectStore.VAULT);
                S3DeleteList list = server.openList()) {
            put(store, name);
            accounts.start(user, "KEYS", "RUNNING");

            assertEquals(StoreFault.WRONG_BUCKET, faultOf(wrong, list));

            assertEquals(List.of("KEYS RUNNING"), accounts.deletions.states(user));
            assertEquals(List.of(1, 1), accounts.vaultsAndFiles(user));
            assertEquals(1, server.names(TestObjectStore.VAULT, "o/" + name).size());
            assertEquals(1, entries());

            run(store, list);
            assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
            assertEquals(List.of(), server.names(TestObjectStore.VAULT, "o/" + name));
        }
    }

    /** Else a restore would bring the account back, without its files. */
    @Test
    void nothingGoesWhileTheGuardOfTheListIsClosed() {
        ObjectName name = accounts.addFile(user, PAGE).name();
        try (S3ObjectStore store = server.open(TestObjectStore.VAULT);
                S3DeleteList closed = server.openUnknownList(TestObjectStore.CONTROL);
                S3DeleteList list = server.openList()) {
            put(store, name);
            accounts.start(user, "KEYS", "RUNNING");

            faultOf(store, closed);

            assertEquals(List.of("KEYS RUNNING"), accounts.deletions.states(user));
            assertEquals(List.of(1, 1), accounts.vaultsAndFiles(user));
            assertEquals(1, server.names(TestObjectStore.VAULT, "o/" + name).size());
            assertEquals(0, entries());

            run(store, list);
            assertEquals(List.of("ROWS RUNNING"), accounts.deletions.states(user));
            assertEquals(1, entries());
        }
    }

    private void run(ObjectStore store, DeleteList list) {
        accounts.steps(new AccountStepDao(), TestVaultClosing.create(), store, list)
                .run(accounts.task(user));
    }

    private StoreFault faultOf(ObjectStore store, DeleteList list) {
        return assertThrows(ObjectStoreException.class, () -> run(store, list)).fault();
    }

    private static void put(S3ObjectStore store, ObjectName... names) {
        for (ObjectName name : names) {
            store.put(name, FILE.length, new ByteArrayInputStream(FILE));
        }
    }

    /** How many entries this task has. Its ID is the name of the file. */
    private long entries() {
        String task = accounts.task(user).id().toString();
        return server.names(TestObjectStore.CONTROL, "deleted/").stream()
                .filter(name -> name.contains(task))
                .count();
    }

    /** The IDs of all versions and delete marks of this file. */
    private static List<String> versions(ObjectName name) {
        ListObjectVersionsResponse all =
                server.admin()
                        .listObjectVersions(request ->
                                request.bucket(TestObjectStore.WITH_VERSIONS).prefix("o/" + name));
        return Stream.concat(
                        all.versions().stream().map(ObjectVersion::versionId),
                        all.deleteMarkers().stream().map(DeleteMarkerEntry::versionId))
                .toList();
    }
}
