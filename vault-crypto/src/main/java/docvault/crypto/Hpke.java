package docvault.crypto;

import com.google.crypto.tink.AccessesPartialKey;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.LowLevelCryptoCaller;
import com.google.crypto.tink.hybrid.HpkeParameters;
import com.google.crypto.tink.hybrid.HpkePrivateKey;
import com.google.crypto.tink.hybrid.HpkePublicKey;
import com.google.crypto.tink.hybrid.subtle.HpkeDecrypt;
import com.google.crypto.tink.hybrid.subtle.HpkeEncrypt;
import com.google.crypto.tink.subtle.X25519;
import com.google.crypto.tink.util.Bytes;
import com.google.crypto.tink.util.SecretBytes;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.util.Arrays;

/**
 * HPKE of suite 1 with Tink: X25519, HKDF-SHA256 and AES-256-GCM, without a prefix. A sealed value
 * is the encapsulated key (32), the ciphertext and the tag (16). Tink makes the key pair of the
 * sender for each value, takes the last argument as HPKE {@code info} and has no other check data.
 */
final class Hpke {

    /** The encapsulated key and the tag. */
    static final int OVERHEAD = KeyBytes.SIZE + AesGcm.TAG_SIZE;

    private static final HpkeParameters PARAMETERS = parameters();

    private Hpke() {}

    @LowLevelCryptoCaller
    static byte[] seal(byte[] publicKey, byte[] content, byte[] info) {
        if (publicKey.length != KeyBytes.SIZE) {
            throw new IllegalArgumentException(
                    "A public key has " + KeyBytes.SIZE + " bytes and not " + publicKey.length);
        }
        try {
            return HpkeEncrypt.create(imported(publicKey)).encrypt(content, info);
        } catch (InvalidKeyException e) {
            throw new IllegalArgumentException("Tink refuses the public key", e);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HPKE does not work here", e);
        }
    }

    /** Throws when one byte of the body or of the info is wrong, or the key pair. */
    @LowLevelCryptoCaller
    static byte[] unseal(SealKeyPair pair, byte[] body, byte[] info)
            throws GeneralSecurityException {
        return HpkeDecrypt.create(imported(pair)).decrypt(body, info);
    }

    static byte[] publicKey(KeyBytes privateKey) {
        byte[] copy = privateKey.copy();
        try {
            return X25519.publicFromPrivate(copy);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("X25519 does not work here", e);
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }

    /** Throws when the public key belongs to another private key. */
    @AccessesPartialKey
    static HpkePrivateKey imported(SealKeyPair pair) throws GeneralSecurityException {
        byte[] copy = pair.privateKey().copy();
        try {
            return HpkePrivateKey.create(
                    imported(pair.publicKey()),
                    SecretBytes.copyFrom(copy, InsecureSecretKeyAccess.get()));
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }

    @AccessesPartialKey
    private static HpkePublicKey imported(byte[] publicKey) throws GeneralSecurityException {
        return HpkePublicKey.create(PARAMETERS, Bytes.copyFrom(publicKey), null);
    }

    private static HpkeParameters parameters() {
        try {
            return HpkeParameters.builder()
                    .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
                    .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
                    .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
                    .setVariant(HpkeParameters.Variant.NO_PREFIX)
                    .build();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Tink refuses the values of suite 1", e);
        }
    }
}
