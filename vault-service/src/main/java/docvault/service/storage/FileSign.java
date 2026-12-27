package docvault.service.storage;

import java.util.Locale;
import java.util.Optional;

/**
 * The first part of a key says for which bucket a file was written (docs/spec/02, section 12.4). So
 * a bucket without a marker still shows that two names changed places.
 */
enum FileSign {
    LOCKED_FILE("o/", BucketRole.VAULT),
    DELETE_LIST("deleted/", BucketRole.CONTROL),
    BACKUP_NOTE("ops/", BucketRole.CONTROL),
    CORPUS_FILE("file/"),
    CORPUS_TEXT("text/"),
    CORPUS_RELEASE("release/"),
    BACKUP_COPY("current/"),
    BACKUP_DUMP("dumps/"),
    BACKUP_REMOVED("removed/");

    private final String prefix;
    private final Optional<BucketRole> home;

    /** Its bucket is neither "vault" nor "control". */
    FileSign(String prefix) {
        this.prefix = prefix;
        this.home = Optional.empty();
    }

    FileSign(String prefix, BucketRole home) {
        this.prefix = prefix;
        this.home = Optional.of(home);
    }

    String prefix() {
        return prefix;
    }

    boolean belongsTo(BucketRole role) {
        return home.equals(Optional.of(role));
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
