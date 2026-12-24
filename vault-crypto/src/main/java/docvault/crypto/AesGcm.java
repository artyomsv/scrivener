package docvault.crypto;

import com.google.crypto.tink.AccessesPartialKey;
import com.google.crypto.tink.Aead;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.LowLevelCryptoCaller;
import com.google.crypto.tink.aead.AesGcmKey;
import com.google.crypto.tink.aead.AesGcmParameters;
import com.google.crypto.tink.aead.subtle.AesGcmAead;
import com.google.crypto.tink.util.SecretBytes;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/**
 * AES-256-GCM of suite 1: nonce (12), ciphertext, tag (16). Tink makes the nonce of each lock
 * itself, and nobody can give one.
 */
final class AesGcm {

    static final int NONCE_SIZE = 12;

    static final int TAG_SIZE = 16;

    private static final AesGcmParameters PARAMETERS = parameters();

    private AesGcm() {}

    static byte[] lock(KeyBytes key, byte[] content, byte[] checkData) {
        try {
            return aead(key).encrypt(content, checkData);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-256-GCM does not work here", e);
        }
    }

    /** Throws when one byte of the body or of the check data is wrong, or the key. */
    static byte[] open(KeyBytes key, byte[] body, byte[] checkData)
            throws GeneralSecurityException {
        return aead(key).decrypt(body, checkData);
    }

    /** The size and the variant of the key are fixed here, so no other form of a key gets in. */
    @AccessesPartialKey
    @LowLevelCryptoCaller
    private static Aead aead(KeyBytes key) throws GeneralSecurityException {
        byte[] copy = key.copy();
        try {
            AesGcmKey tinkKey =
                    AesGcmKey.builder()
                            .setParameters(PARAMETERS)
                            .setKeyBytes(SecretBytes.copyFrom(copy, InsecureSecretKeyAccess.get()))
                            .build();
            return AesGcmAead.create(tinkKey);
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }

    private static AesGcmParameters parameters() {
        try {
            return AesGcmParameters.builder()
                    .setKeySizeBytes(KeyBytes.SIZE)
                    .setIvSizeBytes(NONCE_SIZE)
                    .setTagSizeBytes(TAG_SIZE)
                    .setVariant(AesGcmParameters.Variant.NO_PREFIX)
                    .build();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Tink refuses the values of suite 1", e);
        }
    }
}
