package docvault.service.corpus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.CorpusContent;
import docvault.crypto.CorpusContent.Release;
import docvault.crypto.CorpusPublicKey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Covers({"FR-51", "NFR-06"})
class CorpusKeysTest {

    private static final CorpusContent RELEASE = release(1);

    @TempDir Path folder;

    private Path oldKey;
    private Path oldPublicKey;
    private Path newKey;

    record Config(Path signingKey, Optional<List<Path>> oldPublicKeys) implements CorpusConfig {}

    @BeforeEach
    void writeKeys() throws IOException {
        TestCorpusKey old = new TestCorpusKey();
        oldKey = old.write(folder.resolve("old-key"));
        oldPublicKey = old.writePublic(folder.resolve("old-public-key"));
        newKey = new TestCorpusKey().write(folder.resolve("new-key"));
    }

    @Test
    void aSignatureOfAnOldKeyIsValidWhenItsPublicKeyIsConfigured() {
        byte[] signature = loaded(oldKey).sign(RELEASE);
        CorpusKeys withOldKey = loaded(newKey, oldPublicKey);

        CorpusPublicKey signer = withOldKey.signerOf(RELEASE, signature).orElseThrow();

        assertTrue(signer.hasSigned(RELEASE, signature));
        assertEquals(Optional.empty(), withOldKey.signerOf(release(2), signature));
        assertEquals(Optional.empty(), loaded(newKey).signerOf(RELEASE, signature));
    }

    @Test
    void aNewSignatureComesFromTheCurrentKey() {
        CorpusKeys keys = loaded(newKey, oldPublicKey);

        byte[] signature = keys.sign(RELEASE);

        assertTrue(loaded(newKey).signerOf(RELEASE, signature).isPresent());
        assertEquals(Optional.empty(), loaded(oldKey).signerOf(RELEASE, signature));
    }

    @Test
    void aMissingOrWrongFileIsNotLoaded() throws IOException {
        Path missing = folder.resolve("missing");
        Path wrong = Files.writeString(folder.resolve("wrong"), "TEST");

        assertFalse(keys(missing).load());
        assertFalse(keys(wrong).load());
        assertFalse(keys(oldPublicKey).load());
        assertFalse(keys(newKey, missing).load());
        assertFalse(keys(newKey, wrong).load());
        assertFalse(keys(newKey, oldPublicKey, oldKey).load());
    }

    private static CorpusKeys loaded(Path signingKey, Path... oldPublicKeys) {
        CorpusKeys keys = keys(signingKey, oldPublicKeys);
        assertTrue(keys.load());
        return keys;
    }

    private static CorpusKeys keys(Path signingKey, Path... oldPublicKeys) {
        Optional<List<Path>> old =
                oldPublicKeys.length == 0 ? Optional.empty() : Optional.of(List.of(oldPublicKeys));
        return new CorpusKeys(new Config(signingKey, old));
    }

    private static Release release(int number) {
        return new Release(new UUID(0, 1), number, List.of(), new byte[32]);
    }
}
