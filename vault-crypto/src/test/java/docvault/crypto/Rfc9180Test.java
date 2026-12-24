package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import docvault.arch.Covers;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-CRY-01: the key pairs and the key schedule of suite 1. The values are from the <a
 * href="https://github.com/cfrg/draft-irtf-cfrg-hpke/blob/5f503c564da00b0687b3de75f1dfbdfc4079ad31/test-vectors.json">test
 * vectors of RFC 9180</a>: mode 0, KEM 32, KDF 1, AEAD 2. The ciphertext is the first one of the
 * list.
 */
@Covers("NFR-06")
class Rfc9180Test {

    private static final String RECEIVER_INPUT =
            "dac33b0e9db1b59dbbea58d59a14e7b5896e9bdf98fad6891e99d1686492b9ee";

    private static final String ENCAPSULATED_KEY =
            "6c93e09869df3402d7bf231bf540fadd35cd56be14f97178f0954db94b7fc256";

    private static final String INFO = "4f6465206f6e2061204772656369616e2055726e";

    private static final String KEY =
            "f50b0609186798729ed0564b36ef2ef8044f1f9d05636874d1f46c819c7a669f";

    private static final String NONCE = "151d9929e2449747889bc923";

    private static final String CHECK_DATA = "436f756e742d30";

    private static final String TEXT = "4265617574792069732074727574682c20747275746820626561757479";

    private static final String CIPHERTEXT =
            "e5d84cd531cfb583096e7cfa9641bd3079cf3a91cda813c52deb5f512be9931980a41de125a925cdad859d5b7a";

    /** The input, the private key and the public key, first of the receiver, then of the sender. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    dac33b0e9db1b59dbbea58d59a14e7b5896e9bdf98fad6891e99d1686492b9ee | 497b4502664cfea5d5af0b39934dac72242a74f8480451e1aee7d6a53320333d | 430f4b9859665145a6b1ba274024487bd66f03a2dd577d7753c68d7d7d00c00c
                    2cd7c601cefb3d42a62b04b7a9041494c06c7843818e0ce28a8f704ae7ab20f9 | 179d4b53b6365c45b600c4163b61d95cbc2f4d9e36f1695558dce265ab8bab11 | 6c93e09869df3402d7bf231bf540fadd35cd56be14f97178f0954db94b7fc256
                    """)
    void givesThePublishedKeyPairs(String input, String privateKey, String publicKey) {
        try (KeyBytes key = KeyBytes.copyOf(Vectors.HEX.parseHex(input));
                SealKeyPair pair = DeriveKeyPair.of(key)) {
            assertArrayEquals(Vectors.HEX.parseHex(privateKey), pair.privateKey().copy());
            assertArrayEquals(Vectors.HEX.parseHex(publicKey), pair.publicKey());
        }
    }

    /**
     * The published ciphertext has check data, and Tink takes none. The check data changes only the
     * tag. So the test makes the tag again with the published key and nonce. Tink opens the result
     * only when it calculates the same key and the same nonce from the encapsulated key.
     */
    @Test
    void opensThePublishedCiphertextWithATagWithoutCheckData() throws GeneralSecurityException {
        byte[] text = Vectors.HEX.parseHex(TEXT);
        byte[] published = Vectors.HEX.parseHex(CIPHERTEXT);
        assertArrayEquals(published, encrypted(text, Vectors.HEX.parseHex(CHECK_DATA)));
        byte[] ciphertext = encrypted(text, new byte[0]);
        assertArrayEquals(
                Arrays.copyOf(published, text.length), Arrays.copyOf(ciphertext, text.length));
        byte[] body =
                ByteBuffer.allocate(KeyBytes.SIZE + ciphertext.length)
                        .put(Vectors.HEX.parseHex(ENCAPSULATED_KEY))
                        .put(ciphertext)
                        .array();

        try (KeyBytes input = KeyBytes.copyOf(Vectors.HEX.parseHex(RECEIVER_INPUT));
                SealKeyPair pair = DeriveKeyPair.of(input)) {
            assertArrayEquals(text, Hpke.unseal(pair, body, Vectors.HEX.parseHex(INFO)));
        }
    }

    private static byte[] encrypted(byte[] text, byte[] checkData) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                Cipher.ENCRYPT_MODE,
                new SecretKeySpec(Vectors.HEX.parseHex(KEY), "AES"),
                new GCMParameterSpec(AesGcm.TAG_SIZE * Byte.SIZE, Vectors.HEX.parseHex(NONCE)));
        cipher.updateAAD(checkData);
        return cipher.doFinal(text);
    }
}
