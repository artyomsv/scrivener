package docvault.service.storage;

import io.smallrye.config.ConfigMapping;
import java.nio.file.Path;
import java.util.Optional;

/** The S3 storage (docs/spec/05, section 4). No value has a default. */
@ConfigMapping(prefix = "docvault.storage")
interface StorageConfig {

    String endpoint();

    String region();

    /** The file with the CA of the server. Without it, the public CAs of the image count. */
    Optional<Path> ca();

    /** The public half of the key. */
    String keyId();

    /** The secret half has no other way in: each process of the container can read a variable. */
    Path secretFile();

    Buckets buckets();

    interface Buckets {

        String vault();

        String control();
    }
}
