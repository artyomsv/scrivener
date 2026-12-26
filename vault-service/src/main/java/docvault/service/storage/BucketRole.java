package docvault.service.storage;

import java.util.Locale;

/** What a bucket is for. Its real name is in the configuration. */
enum BucketRole {
    VAULT("o/"),
    CONTROL("deleted/");

    private final String prefix;

    BucketRole(String prefix) {
        this.prefix = prefix;
    }

    /** Of the keys that the service writes there and deletes. */
    String prefix() {
        return prefix;
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
