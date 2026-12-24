import com.google.crypto.tink.Aead;
import com.google.crypto.tink.HybridDecrypt;
import com.google.crypto.tink.HybridEncrypt;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.Key;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.StreamingAead;
import com.google.crypto.tink.aead.AeadConfig;
import com.google.crypto.tink.aead.AesGcmKey;
import com.google.crypto.tink.aead.AesGcmParameters;
import com.google.crypto.tink.hybrid.HpkeParameters;
import com.google.crypto.tink.hybrid.HpkePrivateKey;
import com.google.crypto.tink.hybrid.HpkePublicKey;
import com.google.crypto.tink.hybrid.HybridConfig;
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingKey;
import com.google.crypto.tink.streamingaead.AesGcmHkdfStreamingParameters;
import com.google.crypto.tink.streamingaead.StreamingAeadConfig;
import com.google.crypto.tink.util.Bytes;
import com.google.crypto.tink.util.SecretBytes;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/** Suite 1 of part 01 with the raw keys of Tink for Java. The names follow README, section 17. */
final class Suite1 {
    static final int PART = 1_048_576;
    static final int STREAM_HEADER = 40;
    static final int TAG = 16;
    static final int FIRST_PART = PART - STREAM_HEADER - TAG;
    static final int NEXT_PART = PART - TAG;

    /** Format version and suite, part 01, section 5. */
    private static final byte[] HEAD = {1, 1};

    /** Wrong key, wrong check data, or changed bytes. */
    static final class NotOpened extends Exception {
        private static final long serialVersionUID = 1;

        NotOpened(String reason, Throwable cause) {
            super(reason, cause);
        }
    }

    record KeyPair(byte[] privateKey, byte[] publicKey) {}

    private Suite1() {}

    static void register() throws GeneralSecurityException {
        AeadConfig.register();
        HybridConfig.register();
        StreamingAeadConfig.register();
    }

    // --- Raw keys

    private static KeysetHandle handle(Key key) throws GeneralSecurityException {
        return KeysetHandle.newBuilder()
                .addEntry(KeysetHandle.importKey(key).withFixedId(1).makePrimary())
                .build();
    }

    private static SecretBytes secret(byte[] key) {
        return SecretBytes.copyFrom(key, InsecureSecretKeyAccess.get());
    }

    private static Aead aead(byte[] key) throws GeneralSecurityException {
        AesGcmParameters parameters =
                AesGcmParameters.builder()
                        .setKeySizeBytes(32)
                        .setIvSizeBytes(12)
                        .setTagSizeBytes(16)
                        .setVariant(AesGcmParameters.Variant.NO_PREFIX)
                        .build();
        AesGcmKey imported =
                AesGcmKey.builder().setParameters(parameters).setKeyBytes(secret(key)).build();
        return handle(imported).getPrimitive(RegistryConfiguration.get(), Aead.class);
    }

    static StreamingAead streaming(byte[] key) throws GeneralSecurityException {
        AesGcmHkdfStreamingParameters parameters =
                AesGcmHkdfStreamingParameters.builder()
                        .setKeySizeBytes(32)
                        .setDerivedAesGcmKeySizeBytes(32)
                        .setHkdfHashType(AesGcmHkdfStreamingParameters.HashType.SHA256)
                        .setCiphertextSegmentSizeBytes(PART)
                        .build();
        return handle(AesGcmHkdfStreamingKey.create(parameters, secret(key)))
                .getPrimitive(RegistryConfiguration.get(), StreamingAead.class);
    }

    private static HpkeParameters hpke() throws GeneralSecurityException {
        return HpkeParameters.builder()
                .setVariant(HpkeParameters.Variant.NO_PREFIX)
                .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
                .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
                .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
                .build();
    }

    static KeyPair newKeyPair() throws GeneralSecurityException {
        KeysetHandle made = KeysetHandle.generateNew(hpke(), RegistryConfiguration.get());
        HpkePrivateKey key = (HpkePrivateKey) made.getPrimary().getKey();
        return new KeyPair(
                key.getPrivateKeyBytes().toByteArray(InsecureSecretKeyAccess.get()),
                key.getPublicKey().getPublicKeyBytes().toByteArray());
    }

    static HybridDecrypt opener(KeyPair pair) throws GeneralSecurityException {
        HpkePublicKey publicKey =
                HpkePublicKey.create(hpke(), Bytes.copyFrom(pair.publicKey()), null);
        return handle(HpkePrivateKey.create(publicKey, secret(pair.privateKey())))
                .getPrimitive(RegistryConfiguration.get(), HybridDecrypt.class);
    }

    // --- lock, seal

    private static byte[] body(byte[] envelope) throws NotOpened {
        if (envelope.length < 2 || envelope[0] != HEAD[0] || envelope[1] != HEAD[1]) {
            throw new NotOpened("UNKNOWN_FORMAT", null);
        }
        return Arrays.copyOfRange(envelope, 2, envelope.length);
    }

    private static byte[] envelope(byte[] body) {
        byte[] out = Arrays.copyOf(HEAD, HEAD.length + body.length);
        System.arraycopy(body, 0, out, HEAD.length, body.length);
        return out;
    }

    static byte[] lock(byte[] key, byte[] content, byte[] checkData)
            throws GeneralSecurityException {
        return envelope(aead(key).encrypt(content, checkData));
    }

    static byte[] open(byte[] key, byte[] envelope, byte[] checkData)
            throws GeneralSecurityException, NotOpened {
        byte[] body = body(envelope);
        Aead aead = aead(key);
        try {
            return aead.decrypt(body, checkData);
        } catch (GeneralSecurityException e) {
            throw new NotOpened("NOT_OPENED", e);
        }
    }

    static byte[] seal(byte[] publicKey, byte[] content, byte[] info)
            throws GeneralSecurityException {
        HpkePublicKey key = HpkePublicKey.create(hpke(), Bytes.copyFrom(publicKey), null);
        return envelope(
                handle(key)
                        .getPrimitive(RegistryConfiguration.get(), HybridEncrypt.class)
                        .encrypt(content, info));
    }

    static byte[] unseal(KeyPair pair, byte[] envelope, byte[] info)
            throws GeneralSecurityException, NotOpened {
        byte[] body = body(envelope);
        HybridDecrypt opener = opener(pair);
        try {
            return opener.decrypt(body, info);
        } catch (GeneralSecurityException e) {
            throw new NotOpened("NOT_OPENED", e);
        }
    }

    // --- stream

    static long streamSize(long contentSize) {
        long parts = 1;
        if (contentSize > FIRST_PART) {
            parts += Math.ceilDiv(contentSize - FIRST_PART, (long) NEXT_PART);
        }
        return HEAD.length + STREAM_HEADER + contentSize + parts * TAG;
    }

    static byte[] lockStream(byte[] key, byte[] content, byte[] checkData)
            throws GeneralSecurityException, IOException {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        target.write(HEAD);
        try (OutputStream stream = streaming(key).newEncryptingStream(target, checkData)) {
            stream.write(content);
        }
        return target.toByteArray();
    }

    static byte[] openStream(byte[] key, byte[] envelope, byte[] checkData)
            throws GeneralSecurityException, NotOpened {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        openStream(key, envelope, checkData, target);
        return target.toByteArray();
    }

    /** The source is memory, so each IOException is a refusal of Tink. */
    static void openStream(byte[] key, byte[] envelope, byte[] checkData, OutputStream target)
            throws GeneralSecurityException, NotOpened {
        InputStream source = new ByteArrayInputStream(body(envelope));
        try (InputStream stream = streaming(key).newDecryptingStream(source, checkData)) {
            byte[] chunk = new byte[65_536];
            for (int size = stream.read(chunk); size >= 0; size = stream.read(chunk)) {
                target.write(chunk, 0, size);
            }
        } catch (IOException e) {
            throw new NotOpened("NOT_OPENED", e);
        }
    }
}
