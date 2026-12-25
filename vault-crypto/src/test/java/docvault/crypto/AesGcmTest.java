package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.security.GeneralSecurityException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-CRY-02: the AES-256-GCM part. The values are from the file gcmDecrypt256.rsp of the <a
 * href="https://csrc.nist.gov/projects/cryptographic-algorithm-validation-program/cavp-testing-block-cipher-modes">GCM
 * test vectors of NIST</a> (CAVS 14.0): for seven pairs of sizes, the first value that opens and
 * the first one that does not. All have a nonce of 96 bits and a tag of 128 bits. The order is key,
 * nonce, check data, ciphertext, tag and text.
 */
@Covers("NFR-06")
class AesGcmTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    f5a2b27c74355872eb3ef6c5feafaa740e6ae990d9d48c3bd9bb8235e589f010 | 58d2240f580a31c1d24948e9 | '' | '' | 15e051a5e4a5f5da6cea92e2ebee5bac | ''
                    6dfdafd6703c285c01f14fd10a6012862b2af950d4733abb403b2e745b26945d | 3749d0b3d5bacb71be06ade6 | c0d249871992e70302ae008193d1e89f | '' | 4aa4cc69f84ee6ac16d9bfb4e05de500 | ''
                    4c8ebfe1444ec1b2d503c6986659af2c94fafe945f72c1e8486a5acfedb8a0f8 | 473360e0ad24889959858995 | '' | d2c78110ac7e8f107c0df0570bd7c90c | c26a379b6d98ef2852ead8ce83a833a7 | 7789b41cb3ee548814ca0b388c10b343
                    54e352ea1d84bfe64a1011096111fbe7668ad2203d902a01458c3bbd85bfce14 | df7c3bca00396d0c018495d9 | 7e968d71b50c1f11fd001f3fef49d045 | 426e0efc693b7be1f3018db7ddbb7e4d | ee8257795be6a1164d7e1d2d6cac77a7 | 85fc3dfad9b5a8d3258e4fc44571bd3b
                    6b879203e1a23c90bc4b92e4ee42001f8466b0a168a3b09df9b644182d8242ab | 3e05199e1d56ca0b120694c8 | b21100419dc0a8ea58ef372e5f07e841b2ee5568 | ef4cd1b06520043c369f832448 | 0ac846204a3a5299cef82d7a9b1748a8 | d167388250a59485b3dde40200
                    42f6c25159b8655380f052dd5dad180e76813b60eb813665c5015f26cf32e8f1 | 7248a5ed48f4f1b4a9db3826 | 8e3c74f127dbfe29ac4de0a7c3240ee8aa8d38a82f38ad6b480236c8cd4232057a5502e936bfe22225830fa195a8afce | 26325c3463813a7d59d184a330ef80959637fa6db4f5db3062d3d2ec7e32d82a | 4f39c63d4f215d5b39a58853d3842175 | 9a329cb45b0093e9c00615137dd7dbd1f8b525999af3bfc222315f41817717a7
                    5f72046245d3f4a0877e50a86554bfd57d1c5e073d1ed3b5451f6d0fc2a8507a | ea6f5b391e44b751b26bce6f | 9b3a68c941d42744673fb60fea49075eae77322e7e70e34502c115b6495ebfc796d6290807653c6b53cd84281bd0311656d0013f44619d2748177e99e8f8347c989a7b59f9d8dcf00f31db0684a4a83e037e8777bae55f799b0d | 0e6e0b2114c40769c15958d965a14dcf50b680e0185a4409d77d894ca15b1e698dd83b3536b18c05d8cd0873d1edce8150ecb5 | fdaaff86ceb937502cd9012d03585800 | b0a881b751cc1eb0c912a4cf9bd971983707dbd2411725664503455c55db25cdb19bc669c2654a3a8011de6bf7eff3f9f07834
                    """)
    void opensThePublishedValues(
            String key, String nonce, String checkData, String text, String tag, String expected)
            throws GeneralSecurityException {
        assertArrayEquals(Vectors.HEX.parseHex(expected), open(key, nonce + text + tag, checkData));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    e5a8123f2e2e007d4e379ba114a2fb66e6613f57c72d4e4f024964053028a831 | 51e43385bf533e168427e1ad | '' | '' | 38fe845c66e66bdd884c2aecafd280e6
                    2c392a5eb1a9c705371beda3a901c7c61dca4d93b4291de1dd0dd15ec11ffc45 | 0723fb84a08f4ea09841f32a | 140be561b6171eab942c486a94d33d43 | '' | aa0e1c9b57975bfc91aa137231977d2c
                    c997768e2d14e3d38259667a6649079de77beb4543589771e5068e6cd7cd0b14 | 835090aed9552dbdd45277e2 | '' | 9f6607d68e22ccf21928db0986be126e | f32617f67c574fd9f44ef76ff880ab9f
                    9a0343f850a6427120f764789ffec6d237447b898fbf51d2182f065d3861497d | 3deef6f453dd70d92143adcd | dbb8226a624520863db6897017b2a4f8 | e93165935ac18e3a2845d15fe31a9286 | f5fc50d18766bc3d9e16dd136d45816b
                    de1bb0d8acd23457c593c490e45858698d9acb887cf12c4a2931ea14a010a985 | a787cb34d6f88921f036b833 | 6ffa289ec67aa3c1f8b4068af8d9acadc434cfc2 | ca0e93b01a47910918c18f1d7a | ef745fdf7d78d283b39a4597ca82f8cb
                    fff8747f38466904e99409f9dd8ed202f0e1a3e9e4768fe7f3a0b39c523bbbef | bd4ea7d286dfc0948145e37d | d95546e9a05a8363f848419ce4d96f148a2d722f2bc15e5b6599b7eef1fb8ac52b3a2cf97cd6fecc67fa0bde6367b575 | e8b7aed2ece9207ec158dc6d9b6fbf941197964820a9b0e5d8d30969c89b3e77 | 2379d116e1152171fbc184bc8b760845
                    e36aca93414b13f5313e76a7244588ee116551d1f34c32859166f2eb0ac1a9b7 | e9e701b1ccef6bddd03391d8 | 6a08fe6e55a08f283cec4c4b37676e770f402af6102f548ad473ec6236da764f7076ffd41bbd9611b439362d899682b7b0f839fc5a68d9df54afd1e2b3c4e7d072454ee27111d52193d28b9c4f925d2a8b451675af39191a2cba | 5b059ac6733b6de0e8cf5b88b7301c02c993426f71bb12abf692e9deeacfac1ff1644c87d4df130028f515f0feda636309a24d | 43c7c9c93cc265fc8e192000e0417b5b
                    """)
    void refusesThePublishedWrongValues(
            String key, String nonce, String checkData, String text, String tag) {
        assertThrows(
                GeneralSecurityException.class, () -> open(key, nonce + text + tag, checkData));
    }

    @Test
    void refusesABodyWithoutPlaceForNonceAndTag() {
        try (KeyBytes key = KeyBytes.random()) {
            assertThrows(
                    GeneralSecurityException.class,
                    () -> AesGcm.open(key, new byte[27], new byte[0]));
        }
    }

    private static byte[] open(String key, String body, String checkData)
            throws GeneralSecurityException {
        try (KeyBytes held = KeyBytes.copyOf(Vectors.HEX.parseHex(key))) {
            return AesGcm.open(held, Vectors.HEX.parseHex(body), Vectors.HEX.parseHex(checkData));
        }
    }
}
