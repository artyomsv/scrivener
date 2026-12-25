package docvault.service.corpus;

import docvault.service.ops.TestCertificate;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;

/** A new corpus key for one test, in the form of the real file. */
public final class TestCorpusKey {

    private final KeyPair pair;

    public TestCorpusKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            pair = generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No test key", e);
        }
    }

    /** Both halves, as the service wants them. */
    public Path write(Path file) throws IOException {
        return Files.writeString(file, privateText() + publicText());
    }

    Path writePublic(Path file) throws IOException {
        return Files.writeString(file, publicText());
    }

    private String privateText() {
        return TestCertificate.pem("PRIVATE KEY", pair.getPrivate().getEncoded());
    }

    private String publicText() {
        return TestCertificate.pem("PUBLIC KEY", pair.getPublic().getEncoded());
    }
}
