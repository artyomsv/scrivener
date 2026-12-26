package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Only a cookie of our form is read. The sessions test how it is written. */
@Covers("NFR-02")
class VaultCookieTest {

    private static final String GOOD = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

    @Test
    void theValueIs32BytesAsBase64Url() {
        byte[] expected = new byte[32];
        expected[0] = (byte) 0xfb;
        expected[1] = (byte) 0xf0;

        try (KeyBytes found = VaultCookie.read("-_" + "A".repeat(41)).orElseThrow()) {
            assertArrayEquals(expected, found.copy());
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"", GOOD, GOOD + "AA", GOOD + "=", GOOD + "+", GOOD + "/", GOOD + "\u00e4"})
    void anotherFormIsNoCookie(String value) {
        assertTrue(VaultCookie.read(value).isEmpty());
    }
}
