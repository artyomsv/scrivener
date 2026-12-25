import docvault.service.storage.ObjectStoreException;
import docvault.service.storage.S3ObjectStore;
import docvault.service.storage.StorageKey;
import docvault.service.storage.StorageSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Calls S3 with the client of vault-service, in its image (ci/tls-cases.sh). The service itself
 * does not call S3 yet. Prints one line for each address: "works", or the name of the fault.
 */
public final class S3Probe {

    private static final Path SECRETS = Path.of("/run/secrets");

    private S3Probe() {}

    public static void main(String[] addresses) throws IOException {
        String secret = Files.readString(SECRETS.resolve("s3_app")).strip();
        for (String address : addresses) {
            StorageSettings settings =
                    new StorageSettings(
                            address,
                            "eu-central-1",
                            "vault",
                            Optional.of(SECRETS.resolve("tls_ca")),
                            new StorageKey("app", secret));
            System.out.println(answer(settings));
        }
    }

    private static String answer(StorageSettings settings) {
        try (S3ObjectStore store = S3ObjectStore.open(settings)) {
            store.list(Optional.empty(), 1);
            return "works";
        } catch (ObjectStoreException e) {
            return e.fault().toString();
        }
    }
}
