import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.hybrid.HpkeParameters;
import com.google.crypto.tink.hybrid.HpkePrivateKey;
import com.google.crypto.tink.hybrid.HpkePublicKey;
import com.google.crypto.tink.subtle.X25519;
import com.google.crypto.tink.util.Bytes;
import com.google.crypto.tink.util.SecretBytes;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** RFC 9180 for the one suite of part 01, section 3, and the labels of section 4. */
final class Hpke {
    private static final byte[] KEM_SUITE = concat(ascii("KEM"), new byte[] {0x00, 0x20});
    private static final byte[] HPKE_SUITE = concat(ascii("HPKE"), new byte[] {0x00, 0x20, 0x00, 0x01, 0x00, 0x02});
    private static final byte[] NONE = new byte[0];

    record Pair(byte[] privateKey, byte[] publicKey) {}

    /** Everything that RFC 9180, section 5.1 makes from the shared secret and the info. */
    record Schedule(byte[] context, byte[] secret, byte[] key, byte[] baseNonce, byte[] exporterSecret) {}

    private Hpke() {}

    // --- Labels of part 01, section 4

    static byte[] enc(String label, byte[]... fields) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeField(out, ascii(label));
        for (byte[] field : fields) {
            writeField(out, field);
        }
        return out.toByteArray();
    }

    private static void writeField(ByteArrayOutputStream out, byte[] field) {
        if (field.length > 0xffff) {
            throw new IllegalArgumentException("Field too long");
        }
        out.writeBytes(number(field.length, 2));
        out.writeBytes(field);
    }

    static byte[] id(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    static byte[] unlockKeyInfo(UUID vaultId, String kind) {
        return enc("docvault/v1/unlock-key", id(vaultId), ascii(kind));
    }

    static byte[] unlockKey(byte[] secret, UUID vaultId, String kind) throws GeneralSecurityException {
        return hkdf(secret, unlockKeyInfo(vaultId, kind));
    }

    static byte[] methodKeyInput(byte[] unlockKey, UUID vaultId, UUID methodId) throws GeneralSecurityException {
        return hkdf(unlockKey, enc("docvault/v1/method-key-pair", id(vaultId), id(methodId)));
    }

    static Pair methodKeyPair(byte[] unlockKey, UUID vaultId, UUID methodId) throws GeneralSecurityException {
        return deriveKeyPair(methodKeyInput(unlockKey, vaultId, methodId));
    }

    static byte[] sealMethodInfo(UUID vaultId, UUID methodId, int epoch) {
        byte[] one = {1};
        return enc("docvault/v1/seal/method", one, one, id(vaultId), id(methodId), number(epoch, 4));
    }

    // --- HKDF and RFC 9180

    private static byte[] hkdf(byte[] input, byte[] info) throws GeneralSecurityException {
        return KDF.getInstance("HKDF-SHA256")
                .deriveData(HKDFParameterSpec.ofExtract().addIKM(input).thenExpand(info, 32));
    }

    private static byte[] labeledExtract(byte[] suite, byte[] salt, String label, byte[] input)
            throws GeneralSecurityException {
        HKDFParameterSpec.Builder builder = HKDFParameterSpec.ofExtract();
        if (salt.length > 0) {
            builder.addSalt(salt);
        }
        byte[] labeled = concat(ascii("HPKE-v1"), suite, ascii(label), input);
        return KDF.getInstance("HKDF-SHA256").deriveData(builder.addIKM(labeled).extractOnly());
    }

    private static byte[] labeledExpand(byte[] suite, byte[] key, String label, byte[] info, int length)
            throws GeneralSecurityException {
        byte[] labeled = concat(number(length, 2), ascii("HPKE-v1"), suite, ascii(label), info);
        return KDF.getInstance("HKDF-SHA256")
                .deriveData(HKDFParameterSpec.expandOnly(new SecretKeySpec(key, "Generic"), labeled, length));
    }

    /** RFC 9180, section 7.1.3, for X25519. */
    static Pair deriveKeyPair(byte[] input) throws GeneralSecurityException {
        byte[] extracted = labeledExtract(KEM_SUITE, NONE, "dkp_prk", input);
        byte[] privateKey = labeledExpand(KEM_SUITE, extracted, "sk", NONE, 32);
        return new Pair(privateKey, X25519.publicFromPrivate(privateKey));
    }

    /** Shared secret of RFC 9180, section 4.1. Sender and receiver give the same value. */
    static byte[] sharedSecret(byte[] ownPrivate, byte[] otherPublic, byte[] encapsulated, byte[] receiverPublic)
            throws GeneralSecurityException {
        byte[] agreed = X25519.computeSharedSecret(ownPrivate, otherPublic);
        byte[] extracted = labeledExtract(KEM_SUITE, NONE, "eae_prk", agreed);
        return labeledExpand(KEM_SUITE, extracted, "shared_secret", concat(encapsulated, receiverPublic), 32);
    }

    static Schedule schedule(byte[] sharedSecret, byte[] info) throws GeneralSecurityException {
        byte[] context = concat(
                new byte[] {0},
                labeledExtract(HPKE_SUITE, NONE, "psk_id_hash", NONE),
                labeledExtract(HPKE_SUITE, NONE, "info_hash", info));
        byte[] secret = labeledExtract(HPKE_SUITE, sharedSecret, "secret", NONE);
        return new Schedule(
                context,
                secret,
                labeledExpand(HPKE_SUITE, secret, "key", context, 32),
                labeledExpand(HPKE_SUITE, secret, "base_nonce", context, 12),
                labeledExpand(HPKE_SUITE, secret, "exp", context, 32));
    }

    static byte[] export(Schedule schedule, byte[] context, int length) throws GeneralSecurityException {
        return labeledExpand(HPKE_SUITE, schedule.exporterSecret(), "sec", context, length);
    }

    static byte[] nonce(Schedule schedule, int sequence) {
        byte[] nonce = schedule.baseNonce().clone();
        byte[] counter = number(sequence, nonce.length);
        for (int i = 0; i < nonce.length; i++) {
            nonce[i] ^= counter[i];
        }
        return nonce;
    }

    static byte[] aesGcm(int mode, byte[] key, byte[] nonce, byte[] checkData, byte[] input)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(checkData);
        return cipher.doFinal(input);
    }

    /** One message with a fixed sender key pair and empty check data. The product code must never have this. */
    static byte[] sealWithFixedSender(Pair sender, byte[] receiverPublic, byte[] content, byte[] info)
            throws GeneralSecurityException {
        byte[] shared = sharedSecret(sender.privateKey(), receiverPublic, sender.publicKey(), receiverPublic);
        Schedule schedule = schedule(shared, info);
        return concat(
                sender.publicKey(),
                aesGcm(Cipher.ENCRYPT_MODE, schedule.key(), schedule.baseNonce(), NONE, content));
    }

    // --- Tink

    /** Imports a raw pair into Tink. Tink refuses a public key that does not belong to the private key. */
    static KeysetHandle importIntoTink(Pair pair) throws GeneralSecurityException {
        HpkeParameters parameters = HpkeParameters.builder()
                .setVariant(HpkeParameters.Variant.NO_PREFIX)
                .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
                .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
                .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
                .build();
        HpkePublicKey publicKey = HpkePublicKey.create(parameters, Bytes.copyFrom(pair.publicKey()), null);
        HpkePrivateKey privateKey = HpkePrivateKey.create(
                publicKey, SecretBytes.copyFrom(pair.privateKey(), InsecureSecretKeyAccess.get()));
        return KeysetHandle.newBuilder()
                .addEntry(KeysetHandle.importKey(privateKey).withFixedId(1).makePrimary())
                .build();
    }

    // --- Bytes

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    static byte[] number(int value, int length) {
        byte[] out = new byte[length];
        for (int i = length - 1, rest = value; i >= 0; i--, rest >>>= 8) {
            out[i] = (byte) rest;
        }
        return out;
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }
}
