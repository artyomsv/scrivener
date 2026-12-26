package docvault.service.storage;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/StoreLocation.java,
// EndpointRules.java and LocationRules.java, licence Apache-2.0.
/**
 * Where the locked files are. A value with a wrong form stops here, and the message never repeats
 * it. There is no mode without TLS.
 *
 * @param address https://host or https://host:port
 * @param ca the file with the CA of the server. Without it, the public CAs of the image count
 */
public record StorageSettings(
        String address, String region, String bucket, Optional<Path> ca, StorageKey key) {

    /** 1 to 65535. */
    private static final String PORT =
            "(?:[1-9][0-9]{0,3}|[1-5][0-9]{4}|6[0-4][0-9]{3}"
                    + "|65[0-4][0-9]{2}|655[0-2][0-9]|6553[0-5])";

    private static final Pattern ADDRESS =
            Pattern.compile("https://[a-z0-9]+(?:[.-]+[a-z0-9]+)*(?::" + PORT + ")?");

    private static final Pattern REGION = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    /**
     * No dot and no double hyphen: the client library reads some of these names as another kind of
     * bucket, and then it calls another address.
     */
    private static final Pattern BUCKET = Pattern.compile("(?=.{3,63}$)[a-z0-9]+(?:-[a-z0-9]+)*");

    public StorageSettings {
        require(ADDRESS, address, "the address of S3 has a wrong form");
        require(REGION, region, "the region of S3 has a wrong form");
        require(BUCKET, bucket, "the name of the bucket has a wrong form");
        Objects.requireNonNull(ca, "ca");
        Objects.requireNonNull(key, "key");
    }

    private static void require(Pattern form, String value, String fault) {
        if (!form.matcher(value).matches()) {
            throw new IllegalArgumentException(fault);
        }
    }
}
