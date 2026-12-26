package docvault.service.storage;

import io.smallrye.config.ConfigMapping;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The S3 storage (docs/spec/05, section 4). No value has a default. Only the CA may be missing.
 * Each value is optional here, because the library would stop the start before the start checks,
 * and without their code.
 */
@ConfigMapping(prefix = "docvault.storage")
interface StorageConfig {

    Optional<String> endpoint();

    Optional<String> region();

    /** The file with the CA of the server. Without it, the public CAs of the image count. */
    Optional<Path> ca();

    /** The public half of the key. */
    Optional<String> keyId();

    /** The secret half has no other way in: each process of the container can read a variable. */
    Optional<Path> secretFile();

    Buckets buckets();

    interface Buckets {

        Optional<String> vault();

        Optional<String> control();
    }
}
