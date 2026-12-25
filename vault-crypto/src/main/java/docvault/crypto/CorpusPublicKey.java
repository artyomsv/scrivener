package docvault.crypto;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.ECPublicKey;
import java.util.HexFormat;

/** The public half of a corpus key (part 06, section 16.4). It can check and never sign. */
public final class CorpusPublicKey {

    private static final int ID_BYTES = 8;

    private final ECPublicKey key;

    private CorpusPublicKey(ECPublicKey key) {
        this.key = key;
    }

    /** From {@link #encoded}, for example out of a job packet. */
    public static CorpusPublicKey of(byte[] encoded) {
        return new CorpusPublicKey(EcdsaP256.publicKey(encoded));
    }

    /**
     * From a PEM text with one block "PUBLIC KEY". A text that also holds a private key is refused:
     * an old private key must be deleted and not kept.
     */
    public static CorpusPublicKey ofPem(String text) {
        if (text.contains("PRIVATE KEY")) {
            throw new IllegalArgumentException("The text of a public key holds a private key");
        }
        return blockOf(text);
    }

    static CorpusPublicKey blockOf(String text) {
        return of(PemBlock.read(text, "PUBLIC KEY"));
    }

    /** The form of X.509 (SubjectPublicKeyInfo). */
    public byte[] encoded() {
        return key.getEncoded();
    }

    /** The first 16 hex characters of the SHA-256 of {@link #encoded}. It is no secret. */
    public String id() {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(encoded());
            return HexFormat.of().formatHex(hash, 0, ID_BYTES);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("This Java has no SHA-256", e);
        }
    }

    /** True only if the private half of this key signed exactly this content. */
    public boolean hasSigned(CorpusContent content, byte[] signature) {
        return hasSigned(CorpusText.of(content), signature);
    }

    boolean hasSigned(byte[] text, byte[] signature) {
        return EcdsaP256.verify(key, text, signature);
    }

    @Override
    public String toString() {
        return "CorpusPublicKey[" + id() + "]";
    }
}
