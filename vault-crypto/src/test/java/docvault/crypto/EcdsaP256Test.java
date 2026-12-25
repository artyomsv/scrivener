package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The published values are from <a
 * href="https://www.rfc-editor.org/rfc/rfc6979.html#appendix-A.2.5">RFC 6979, A.2.5</a>: the key,
 * and r and s for SHA-256. Our signatures use a random number, so the values are only checked.
 */
@Covers("NFR-06")
class EcdsaP256Test {

    /** The form of X.509 for a point on P-256, without the point. */
    private static final String HEAD = "3059301306072a8648ce3d020106082a8648ce3d03010703420004";

    private static final String KEY =
            HEAD
                    + "60fed4ba255a9d31c961eb74c6356d68c049b8923b61fa6ce669622e60f29fb6"
                    + "7903fe1008b8bc99a41ae9e95628bc64f2f1b20c2d7e9f5177a3c294d4462299";

    private static final String SIGNATURE =
            "efd48b2aacb6a8fd1140dd9cd45e81d69d2c877b56aaf991c34d0ea84eaf3716"
                    + "f7cb1c942d657c41d436c7a1b6e29f65f3e900dbb9aff4064dc4ab2f843acda8";

    @ParameterizedTest
    @CsvSource({
        "sample, " + SIGNATURE,
        "test, f1abb023518351cd71d881567b1ea663ed3efcf6c5132b354f28d3b0b7d38367"
                + "019f4113742a2b14bd25926b49c649155f267e60d3814b4c0cc84250e46f0083"
    })
    void acceptsThePublishedSignatures(String text, String signature) {
        byte[] value = Vectors.HEX.parseHex(signature);

        assertTrue(EcdsaP256.verify(publishedKey(), bytes(text), value));
        assertFalse(EcdsaP256.verify(publishedKey(), bytes(text + "."), value));
    }

    @Test
    void eachChangedByteIsSeen() {
        for (int place = 0; place < EcdsaP256.SIGNATURE_SIZE; place++) {
            byte[] value = Vectors.HEX.parseHex(SIGNATURE);
            value[place] ^= 1;

            assertFalse(
                    EcdsaP256.verify(publishedKey(), bytes("sample"), value),
                    String.valueOf(place));
        }
    }

    /** The zeros of 64 bytes are the fault of some old versions of Java (CVE-2022-21449). */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 63, 64, 65, 128})
    void anotherSizeAndZerosAreNoSignature(int size) {
        assertFalse(EcdsaP256.verify(publishedKey(), bytes("sample"), new byte[size]));
        if (size != EcdsaP256.SIGNATURE_SIZE) {
            byte[] value = Arrays.copyOf(Vectors.HEX.parseHex(SIGNATURE), size);
            assertFalse(EcdsaP256.verify(publishedKey(), bytes("sample"), value));
        }
    }

    @Test
    void aNewSignatureHas64BytesAndIsAccepted() {
        KeyPair pair = CorpusSamples.newPair("secp256r1");
        ECPrivateKey privateKey = EcdsaP256.privateKey(pair.getPrivate().getEncoded());
        ECPublicKey publicKey = EcdsaP256.publicKey(pair.getPublic().getEncoded());

        byte[] value = EcdsaP256.sign(privateKey, bytes("TEST"));

        assertEquals(64, value.length);
        assertTrue(EcdsaP256.verify(publicKey, bytes("TEST"), value));
        assertFalse(EcdsaP256.verify(publishedKey(), bytes("TEST"), value));
    }

    @Test
    void aKeyOfAnotherCurveOrNoKeyIsRefused() {
        KeyPair other = CorpusSamples.newPair("secp384r1");
        byte[] privateKey = other.getPrivate().getEncoded();
        byte[] publicKey = other.getPublic().getEncoded();

        assertRefused(() -> EcdsaP256.privateKey(privateKey));
        assertRefused(() -> EcdsaP256.publicKey(publicKey));
        assertRefused(() -> EcdsaP256.privateKey(bytes("TEST")));
        assertRefused(() -> EcdsaP256.publicKey(bytes("TEST")));
    }

    @Test
    void aKeyKeepsItsForm() {
        assertArrayEquals(Vectors.HEX.parseHex(KEY), publishedKey().getEncoded());
    }

    private static ECPublicKey publishedKey() {
        return EcdsaP256.publicKey(Vectors.HEX.parseHex(KEY));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void assertRefused(Runnable use) {
        assertThrows(IllegalArgumentException.class, use::run);
    }
}
