package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StoredTextTest {

    private static final String TEXT = "CANARY-text";

    /** In lines of 76 characters. The text goes over the end of the first line. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 49, 50, 51})
    void theBytesOfATextAreFoundAtEachPlace(int before) {
        String rows = "<c>" + base64("x".repeat(before) + TEXT + "yz") + "</c>";

        assertFalse(rows.contains(TEXT));
        assertTrue(StoredText.isIn(rows, TEXT), rows);
        assertFalse(StoredText.isIn(rows, "CANARY-note"), rows);
    }

    @Test
    void theTextAndItsHexFormAreFound() {
        String hex = HexFormat.of().formatHex(TEXT.getBytes(StandardCharsets.UTF_8));

        assertTrue(StoredText.isIn("<c>a CANARY-text b</c>", TEXT));
        assertTrue(StoredText.isIn("<c>\\x00" + hex + "00</c>", TEXT));
        assertFalse(StoredText.isIn("<c></c>", TEXT));
    }

    @Test
    void theLinesOfTheTestAreReallyBroken() {
        assertEquals(2, base64("x".repeat(51) + TEXT).lines().count());
    }

    private static String base64(String text) {
        return Base64.getMimeEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}
