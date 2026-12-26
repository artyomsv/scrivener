package docvault.service.storage;

import io.vertx.core.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/**
 * The file in a bucket that says whose bucket it is (docs/spec/02, section 12.4). It holds the role
 * too, so two buckets that changed places are found.
 */
record BucketMarker(UUID installation, BucketRole role) {

    /** Outside of the keys of the files and of the delete list, so no list finds it. */
    static final String KEY = "installation.json";

    byte[] json() {
        return new JsonObject()
                .put("installationId", installation.toString())
                .put("bucket", role.toString())
                .encode()
                .getBytes(StandardCharsets.UTF_8);
    }

    /** Empty when the text is no marker. */
    static Optional<BucketMarker> parse(byte[] text) {
        try {
            JsonObject json = new JsonObject(new String(text, StandardCharsets.UTF_8));
            UUID installation = UUID.fromString(json.getString("installationId"));
            String bucket = json.getString("bucket");
            for (BucketRole role : BucketRole.values()) {
                if (role.toString().equals(bucket)) {
                    return Optional.of(new BucketMarker(installation, role));
                }
            }
            return Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
