package docvault.service.storage;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/StoreKeys.java, licence Apache-2.0.
/** The S3 key of this service. A log line with this record in it shows no part of the key. */
public record StorageKey(String name, String secret) {

    private static final int MOST = 512;

    public StorageKey {
        if (!isValid(name) || !isValid(secret)) {
            throw new IllegalArgumentException("a part of the S3 key has a wrong form");
        }
    }

    /** A space or a line break is a mistake of a copy, and a line break could add a header. */
    private static boolean isValid(String text) {
        return !text.isEmpty()
                && text.length() <= MOST
                && text.chars().allMatch(letter -> letter > ' ' && letter < 0x7F);
    }

    @Override
    public String toString() {
        return "StorageKey[***]";
    }
}
