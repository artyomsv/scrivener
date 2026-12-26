package docvault.service.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;

/**
 * Writes and reads the largest file of L11. {@link S3ObjectStoreTest} starts it as an own process
 * with a small heap. An exit code that is not 0 is a fault.
 */
final class LargeFile {

    static final long BYTES = 50_000_000;
    static final String SECRET = "TEST_SECRET";

    /** Holds the whole file in memory. It proves that the heap is too small for this. */
    static final String WHOLE = "whole";

    static final String IN_PARTS = "in-parts";

    private LargeFile() {}

    /** The words: address of the server, file of the CA, name of the key, way to read. */
    public static void main(String[] words) throws IOException, NoSuchAlgorithmException {
        StorageSettings settings =
                new StorageSettings(
                        TestObjectStore.ADDRESS,
                        "us-east-1",
                        TestObjectStore.VAULT,
                        Optional.of(Path.of(words[1])),
                        new StorageKey(words[2], System.getenv(SECRET)));
        ObjectName name = ObjectName.random();
        try (S3ObjectStore store =
                TestObjectStore.opened(
                        S3ObjectStore.open(settings, TestObjectStore.only(words[0])))) {
            store.put(name, BYTES, source(words[3]));
            byte[] stored;
            try (InputStream content = store.open(name, BYTES)) {
                stored = hash(content);
            }
            store.deleteAllVersions(name);
            if (!MessageDigest.isEqual(hash(new TestText(BYTES)), stored)) {
                throw new IllegalStateException("The file came back with other bytes");
            }
        }
    }

    private static InputStream source(String way) throws IOException {
        InputStream text = new TestText(BYTES);
        return way.equals(WHOLE) ? new ByteArrayInputStream(text.readAllBytes()) : text;
    }

    private static byte[] hash(InputStream content) throws IOException, NoSuchAlgorithmException {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        byte[] part = new byte[64 * 1024];
        for (int got = content.read(part); got != -1; got = content.read(part)) {
            hash.update(part, 0, got);
        }
        return hash.digest();
    }
}
