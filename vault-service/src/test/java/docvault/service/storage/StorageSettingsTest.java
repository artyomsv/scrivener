package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Covers("NFR-62")
class StorageSettingsTest {

    private static final String ADDRESS = "https://s3.localhost:8333";
    private static final StorageKey KEY = new StorageKey("TEST-key", "CANARY-secret");

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://canary.localhost:8333",
                "https://canary:canary@s3.localhost",
                "https://canary.localhost/",
                "https://canary.localhost/path",
                "https://canary.localhost?a=b",
                "https://canary.localhost:0",
                "https://canary.localhost:65536",
                "https://canary.localhost:99999",
                "https://CANARY.localhost",
                "https://[::1]:8333",
                "canary.localhost",
                ""
            })
    void aWrongAddressIsRefusedAndNotRepeated(String address) {
        assertRefused(() -> settings(address, "us-east-1", "vault"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"ab", "Canary", "canary.name", "canary--x-s3", "-canary", "canary/", ""})
    void aWrongBucketIsRefused(String bucket) {
        assertRefused(() -> settings(ADDRESS, "us-east-1", bucket));
        assertRefused(() -> settings(ADDRESS, "us-east-1", "a".repeat(64)));
        assertRefused(() -> settings(ADDRESS, "canary region", "vault"));
    }

    @Test
    void aGoodValueStays() {
        for (String port : new String[] {"", ":1", ":443", ":9999", ":59999", ":60000", ":65535"}) {
            String address = "https://s3.localhost" + port;
            assertEquals(address, settings(address, "us-east-1", "vault").address());
        }
        assertEquals("a".repeat(63), settings(ADDRESS, "local", "a".repeat(63)).bucket());
    }

    @Test
    void theKeyIsInNoText() {
        assertFalse(KEY.toString().contains("CANARY-"));
        assertFalse(settings(ADDRESS, "us-east-1", "vault").toString().contains("CANARY-"));
        assertRefused(() -> new StorageKey("TEST-key", "canary\nline"));
        assertRefused(() -> new StorageKey("TEST-key", ""));
    }

    @Test
    void aNameIsRandomAndHoldsNothingElse() {
        ObjectName name = ObjectName.random();

        assertEquals(4, name.value().version());
        assertEquals(name.value(), UUID.fromString(name.toString()));
        assertNotEquals(name, ObjectName.random());
    }

    private static StorageSettings settings(String address, String region, String bucket) {
        return new StorageSettings(address, region, bucket, Optional.empty(), KEY);
    }

    private static void assertRefused(Executable call) {
        String message = assertThrows(IllegalArgumentException.class, call).getMessage();
        assertFalse(message.contains("anary"), message);
    }
}
