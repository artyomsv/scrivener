package docvault.crypto;

import com.google.crypto.tink.AccessesPartialKey;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.hybrid.HpkeParameters;
import com.google.crypto.tink.hybrid.HpkePrivateKey;
import com.google.crypto.tink.hybrid.HpkePublicKey;
import com.google.crypto.tink.subtle.X25519;
import com.google.crypto.tink.util.Bytes;
import com.google.crypto.tink.util.SecretBytes;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/** HPKE of suite 1 with Tink: X25519, HKDF-SHA256 and AES-256-GCM, without a prefix. */
final class Hpke {

    private static final HpkeParameters PARAMETERS = parameters();

    private Hpke() {}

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
