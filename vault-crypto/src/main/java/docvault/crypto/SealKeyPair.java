package docvault.crypto;

/**
 * An X25519 key pair that opens what was sealed to its public key. {@link #close()} overwrites the
 * private key. The public key is no secret.
 */
public final class SealKeyPair implements AutoCloseable {

    private final KeyBytes privateKey;

    private final byte[] publicKey;

    /** Takes both values themselves, so nobody else may keep or close them. */
    SealKeyPair(KeyBytes privateKey, byte[] publicKey) {
        this.privateKey = privateKey;
        this.publicKey = publicKey;
    }

    /** A new array with the 32 bytes of the public key. */
    public byte[] publicKey() {
        return publicKey.clone();
    }

    KeyBytes privateKey() {
        return privateKey;
    }

    /** Overwrites the private key. After this, the pair opens nothing. */
    @Override
    public void close() {
        privateKey.close();
    }

    @Override
    public String toString() {
        return "SealKeyPair[" + KeyBytes.SIZE + "]";
    }
}
