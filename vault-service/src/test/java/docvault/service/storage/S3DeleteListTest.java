package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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

    @Test
    void aFaultHasOnlyItsName() throws IOException, GeneralSecurityException {
        try (StandInStore server = new StandInStore(StandInStore.refusal(403, "AccessDenied"));
                S3DeleteList list = server.openList()) {
            ObjectStoreException failure =
                    assertThrows(
                            ObjectStoreException.class,
                            () -> list.add(DAY, NAME, bytes("TEST-entry")));

            assertEquals(StoreFault.ACCESS_DENIED, failure.fault());
            assertFalse(failure.toString().contains(StandInStore.HIDDEN), failure::toString);
            assertNull(failure.getCause());
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
