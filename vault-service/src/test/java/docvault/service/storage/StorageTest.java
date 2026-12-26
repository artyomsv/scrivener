package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.ops.TestCertificate;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Which values the start takes. No call is sent: the storage may be away at the start. */
@Covers("NFR-62")
class StorageTest {

    private static final String ENDPOINT = "https://localhost:8333";
    private static final TestCertificate CERTIFICATE = new TestCertificate();

    @TempDir static Path folder;

    private static Path ca;
    private static Path secret;

    private record Config(
            Optional<String> endpoint,
            Optional<String> region,
            Optional<Path> ca,
            Optional<String> keyId,
            Optional<Path> secretFile,
            Buckets buckets)
            implements StorageConfig {}

    private record Names(Optional<String> vault, Optional<String> control)
            implements StorageConfig.Buckets {}

    @BeforeAll
    static void writeFiles() throws IOException {
        CERTIFICATE.start();
        ca = CERTIFICATE.certificate();
        secret = Files.writeString(folder.resolve("secret"), "TEST-secret\n");
    }

    @AfterAll
    static void deleteFiles() {
        CERTIFICATE.stop();
    }

    @Test
    void goodValuesMakeBothClientsWithoutACall() {
        Storage storage = storage(ENDPOINT, Optional.of(ca), "TEST-key", secret);
        try {
            assertTrue(storage.open());
            // The client refuses this machine as S3, so the call shows that it uses the address.
            ObjectStoreException fault =
                    assertThrows(
                            ObjectStoreException.class,
                            () ->
                                    storage.files()
                                            .deleteAllVersions(new ObjectName(UUID.randomUUID())));
            assertEquals(StoreFault.ADDRESS_REFUSED, fault.fault());
        } finally {
            storage.close();
        }
    }

    /** A storage with a public certificate (docs/spec/05, section 4). */
    @Test
    void theCaIsOptional() {
        Storage storage = storage(ENDPOINT, Optional.empty(), "TEST-key", secret);
        assertTrue(storage.open());
        storage.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:8333", "localhost:8333", ""})
    void anAddressWithoutTlsIsRefused(String endpoint) {
        assertRefused(storage(endpoint, Optional.of(ca), "TEST-key", secret));
    }

    @Test
    void aMissingOrWrongFileOfTheCaIsRefused() throws IOException {
        Path empty = Files.writeString(folder.resolve("empty-ca"), "");
        Path text = Files.writeString(folder.resolve("text"), "TEST-text");

        for (Path file : new Path[] {folder.resolve("nothing"), empty, text}) {
            assertRefused(storage(ENDPOINT, Optional.of(file), "TEST-key", secret));
        }
    }

    @Test
    void aMissingOrEmptyKeyIsRefused() throws IOException {
        Path empty = Files.writeString(folder.resolve("empty-secret"), "\n");
        Path lines = Files.writeString(folder.resolve("lines"), "TEST-one\nTEST-two\n");

        for (Path file : new Path[] {folder.resolve("nothing"), empty, lines}) {
            assertRefused(storage(ENDPOINT, Optional.of(ca), "TEST-key", file));
        }
        assertRefused(storage(ENDPOINT, Optional.of(ca), "", secret));
    }

    /** Only the CA may be missing. */
    @Test
    void eachMissingValueIsRefused() {
        Optional<String> address = Optional.of(ENDPOINT);
        Optional<String> region = Optional.of("us-east-1");
        Optional<String> key = Optional.of("TEST-key");
        Optional<Path> file = Optional.of(secret);
        Optional<String> bucket = Optional.of("vault");
        Names both = new Names(bucket, Optional.of("control"));
        Optional<Path> noCa = Optional.empty();

        for (Config config :
                List.of(
                        new Config(Optional.empty(), region, noCa, key, file, both),
                        new Config(address, Optional.empty(), noCa, key, file, both),
                        new Config(address, region, noCa, Optional.empty(), file, both),
                        new Config(address, region, noCa, key, Optional.empty(), both),
                        new Config(
                                address,
                                region,
                                noCa,
                                key,
                                file,
                                new Names(Optional.empty(), bucket)),
                        new Config(
                                address,
                                region,
                                noCa,
                                key,
                                file,
                                new Names(bucket, Optional.empty())),
                        // The delete list would be in the backup of the files.
                        new Config(address, region, noCa, key, file, new Names(bucket, bucket)))) {
            assertRefused(new Storage(config));
        }
    }

    private static void assertRefused(Storage storage) {
        try {
            assertFalse(storage.open());
        } finally {
            storage.close();
        }
    }

    private static Storage storage(
            String endpoint, Optional<Path> ca, String keyId, Path secretFile) {
        return new Storage(
                new Config(
                        Optional.of(endpoint),
                        Optional.of("us-east-1"),
                        ca,
                        Optional.of(keyId),
                        Optional.of(secretFile),
                        new Names(Optional.of("vault"), Optional.of("control"))));
    }
}
