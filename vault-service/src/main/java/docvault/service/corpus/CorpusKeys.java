package docvault.service.corpus;

import docvault.crypto.CorpusContent;
import docvault.crypto.CorpusPublicKey;
import docvault.crypto.CorpusSigningKey;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Signs source versions and releases with the current key, and checks them with the current and all
 * old public keys (docs/spec/06, section 16.4).
 */
@Singleton
public class CorpusKeys {

    private final CorpusConfig config;

    private CorpusSigningKey current;
    private List<CorpusPublicKey> trusted = List.of();

    @Inject
    CorpusKeys(CorpusConfig config) {
        this.config = config;
    }

    /**
     * Reads all keys. The answer is false when a file is missing or holds no key of the right form.
     * The start checks call it once, before all other work.
     */
    public boolean load() {
        try {
            current = CorpusSigningKey.ofPem(Files.readString(config.signingKey()));
            List<CorpusPublicKey> keys = new ArrayList<>();
            keys.add(current.publicKey());
            for (Path file : config.oldPublicKeys().orElse(List.of())) {
                keys.add(CorpusPublicKey.ofPem(Files.readString(file)));
            }
            trusted = List.copyOf(keys);
            return true;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    byte[] sign(CorpusContent content) {
        return current.sign(content);
    }

    /**
     * The trusted key that made this signature. It is empty when the content or the signature was
     * changed. A job packet gets this key, because it may be an old one.
     */
    Optional<CorpusPublicKey> signerOf(CorpusContent content, byte[] signature) {
        return trusted.stream().filter(key -> key.hasSigned(content, signature)).findFirst();
    }
}
