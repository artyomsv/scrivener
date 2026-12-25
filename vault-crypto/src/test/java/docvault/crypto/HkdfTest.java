package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.KDF;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-CRY-02: the HKDF part. The values are the test cases 1 to 3 of <a
 * href="https://www.rfc-editor.org/rfc/rfc5869.html#appendix-A">RFC 5869, appendix A</a>.
 */
@Covers("NFR-06")
class HkdfTest {

    /** Test case 3: no salt and no info, as in suite 1. */
    private static final String LONG_OUTPUT =
            "8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8";

    /** The first 32 bytes do not change with the length of the output. */
    @Test
    void givesThePublishedValueWithoutASalt() {
        byte[] output = Hkdf.derive(Vectors.HEX.parseHex("0b".repeat(22)), new byte[0]);

        assertEquals(32, output.length);
        assertArrayEquals(Arrays.copyOf(Vectors.HEX.parseHex(LONG_OUTPUT), 32), output);
    }

    /** Suite 1 has no salt and a fixed size. So these cases test the algorithm of this Java. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b | 000102030405060708090a0b0c | f0f1f2f3f4f5f6f7f8f9 | 3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865
                    000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f303132333435363738393a3b3c3d3e3f404142434445464748494a4b4c4d4e4f | 606162636465666768696a6b6c6d6e6f707172737475767778797a7b7c7d7e7f808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9fa0a1a2a3a4a5a6a7a8a9aaabacadaeaf | b0b1b2b3b4b5b6b7b8b9babbbcbdbebfc0c1c2c3c4c5c6c7c8c9cacbcccdcecfd0d1d2d3d4d5d6d7d8d9dadbdcdddedfe0e1e2e3e4e5e6e7e8e9eaebecedeeeff0f1f2f3f4f5f6f7f8f9fafbfcfdfeff | b11e398dc80327a1c8e7f78c596a49344f012eda2d4efad8a050cc4c19afa97c59045a99cac7827271cb41c65e590e09da3275600c2f09b8367793a9aca3db71cc30c58179ec3e87c14c01d5c1f3434f1d87
                    """)
    void thisJavaGivesThePublishedValues(String input, String salt, String info, String output)
            throws GeneralSecurityException {
        byte[] expected = Vectors.HEX.parseHex(output);

        byte[] actual =
                KDF.getInstance(Hkdf.ALGORITHM)
                        .deriveData(
                                HKDFParameterSpec.ofExtract()
                                        .addIKM(
                                                new SecretKeySpec(
                                                        Vectors.HEX.parseHex(input), "Generic"))
                                        .addSalt(Vectors.HEX.parseHex(salt))
                                        .thenExpand(Vectors.HEX.parseHex(info), expected.length));

        assertArrayEquals(expected, actual);
    }
}
