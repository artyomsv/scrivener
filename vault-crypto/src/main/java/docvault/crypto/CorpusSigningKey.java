package docvault.crypto;

import java.nio.charset.StandardCharsets;
import java.security.interfaces.ECPrivateKey;
import java.util.Arrays;

/**
 * The key pair that signs source versions and releases (part 06, section 16.4). No method gives the
 * private half back, so it cannot reach a log, an answer or a job packet.
 */
public final class CorpusSigningKey {

    /** No signed content starts like this: the first two bytes would be the length of a label. */
    private static final byte[] PROOF = "pair of keys".getBytes(StandardCharsets.UTF_8);

    private final ECPrivateKey privateKey;

    private final CorpusPublicKey publicKey;

    private CorpusSigningKey(ECPrivateKey privateKey, CorpusPublicKey publicKey) {
        this.privateKey = privateKey;
        this.publicKey = publicKey;
    }

    /** From a PEM text with one block "PRIVATE KEY" and one block "PUBLIC KEY" of the same pair. */
    public static CorpusSigningKey ofPem(String text) {
        CorpusPublicKey publicKey = CorpusPublicKey.blockOf(text);
        ECPrivateKey privateKey = privateBlockOf(text);
        if (!publicKey.hasSigned(PROOF, EcdsaP256.sign(privateKey, PROOF))) {
            throw new IllegalArgumentException("The two keys are not of the same pair");
        }
        return new CorpusSigningKey(privateKey, publicKey);
    }

    private static ECPrivateKey privateBlockOf(String text) {
        byte[] encoded = PemBlock.read(text, "PRIVATE KEY");
        try {
            return EcdsaP256.privateKey(encoded);
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    /** 64 bytes. The same content gets another signature each time. */
    public byte[] sign(CorpusContent content) {
        return EcdsaP256.sign(privateKey, CorpusText.of(content));
    }

    public CorpusPublicKey publicKey() {
        return publicKey;
    }

    /** Only the ID of the public half. */
    @Override
    public String toString() {
        return "CorpusSigningKey[" + publicKey.id() + "]";
    }
}
