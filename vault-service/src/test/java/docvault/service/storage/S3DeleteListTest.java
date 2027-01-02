package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.model.S3Object;

/** The delete list in a real bucket, in the form that the backup job copies (part 02, 12.1). */
@Covers("NFR-54")
class S3DeleteListTest {

    private static final LocalDate DAY = LocalDate.of(1970, 1, 1);
    private static final UUID NAME = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Test
    void aSecondTryReplacesTheFile() {
        try (TestObjectStore server = TestObjectStore.start();
                S3DeleteList list = server.openList()) {
            list.add(DAY, NAME, bytes("TEST-first"));
            list.add(DAY, NAME, bytes("TEST-second"));

            assertEquals("TEST-second", list.read(DAY, NAME).map(S3DeleteListTest::text).get());
            assertTrue(list.read(DAY.plusDays(1), NAME).isEmpty(), "it is not in the list");

            String key = "deleted/1970-01-01/" + NAME + ".json";
            List<String> keys =
                    server
                            .admin()
                            .listObjectsV2(request -> request.bucket(TestObjectStore.CONTROL))
                            .contents()
                            .stream()
                            .map(S3Object::key)
                            .toList();
            assertEquals(List.of(key), keys);
            assertEquals(
                    "TEST-second",
                    server.admin()
                            .getObjectAsBytes(
                                    request -> request.bucket(TestObjectStore.CONTROL).key(key))
                            .asUtf8String());
        }
    }

    /** Our code never writes one of the others, so it also never deletes one. */
    @Test
    void onlyOldFilesWithTheExactNameAreFoundAndDeleted() {
        DeleteListFile first = new DeleteListFile(DAY, NAME);
        DeleteListFile second = new DeleteListFile(DAY.plusDays(1), NAME);
        DeleteListFile third = new DeleteListFile(DAY.plusDays(2), NAME);
        String entry = "/" + NAME + ".json";
        List<String> others =
                List.of(
                        "deleted/1970-01-01/" + NAME,
                        "deleted/1970-01-01/" + NAME + ".json.old",
                        "deleted/1970-01-01/TEST-clock.json",
                        "deleted/1970-01-01/TESTX" + entry,
                        "deleted/1970-01-03" + entry,
                        "deleted/1970-01-32" + entry,
                        "deleted/TEST" + entry,
                        "ops/1970-01-01" + entry);
        try (TestObjectStore server = TestObjectStore.start();
                S3DeleteList list = server.openList()) {
            list.add(first.day(), first.name(), bytes("TEST-entry"));
            list.add(second.day(), second.name(), bytes("TEST-entry"));
            others.forEach(key ->
                    server.admin()
                            .putObject(
                                    request -> request.bucket(TestObjectStore.CONTROL).key(key),
                                    RequestBody.fromString("TEST-other")));
            LocalDate end = DAY.plusDays(2);

            // The one of 1970-01-03 has the right form. The one below "ops/" is not in the list.
            assertEquals(new DeleteListNames(List.of(first, second, third), 6), list.names(10));
            assertEquals(List.of(first, second), list.before(end, Optional.empty(), 10));
            assertEquals(List.of(first), list.before(end, Optional.empty(), 1));
            assertEquals(List.of(second), list.before(end, Optional.of(first), 1));
            assertEquals(List.of(), list.before(end, Optional.of(second), 1));

            list.delete(first);
            list.delete(first);
            list.delete(second);
            assertEquals(others, server.names(TestObjectStore.CONTROL, ""));
        }
    }

    /** S3 gives max 1,000 names in one answer. A restore must not lose the others. */
    @Test
    void aListWithMoreNamesThanOneAnswerIsWhole() {
        int files = 1_001;
        try (TestObjectStore server = TestObjectStore.start();
                S3DeleteList list = server.openList()) {
            assertEquals(
                    new DeleteListNames(List.of(), 0),
                    list.names(files),
                    "nobody has deleted anything, and this is no fault");
            IntStream.range(0, files)
                    .parallel()
                    .forEach(number -> list.add(DAY, new UUID(0, number), bytes("TEST-entry")));

            DeleteListNames names = list.names(files + 1);

            assertEquals(files, names.files().size());
            assertEquals(new UUID(0, files - 1), names.files().getLast().name());
            assertEquals(0, names.unknownNames());
        }
    }

    @Test
    void aFaultHasOnlyItsName() throws IOException, GeneralSecurityException {
        try (StandInStore server = new StandInStore(StandInStore.refusal(403, "AccessDenied"));
                S3DeleteList list = server.openList()) {
            ObjectStoreException failure =
                    assertThrows(
                            ObjectStoreException.class,
                            () -> list.add(DAY, NAME, bytes("TEST-entry")));

            assertEquals(StoreFault.ACCESS_DENIED, failure.fault());
            assertEquals(
                    StoreFault.ACCESS_DENIED,
                    assertThrows(ObjectStoreException.class, () -> list.read(DAY, NAME)).fault());
            assertFalse(failure.toString().contains(StandInStore.HIDDEN), failure::toString);
            assertNull(failure.getCause());
        }
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
