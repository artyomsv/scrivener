package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The key pair part of T-CRY-01. The values are from the <a
 * href="https://github.com/cfrg/draft-irtf-cfrg-hpke/blob/5f503c564da00b0687b3de75f1dfbdfc4079ad31/test-vectors.json">test
 * vectors of RFC 9180</a>: mode 0, KEM 32, KDF 1, AEAD 2.
 */
class Rfc9180Test {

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
}
