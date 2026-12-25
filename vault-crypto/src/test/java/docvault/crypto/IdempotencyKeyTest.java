package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The expected values come from a script with node:crypto, not from our Java code. */
@Covers("NFR-05")
class IdempotencyKeyTest {

    private static final String TEXT = "00112233-4455-4677-8899-aabbccddeeff";
    private static final String PATH = "/api/uploads";

    private static final IdempotencyKey KEY = IdempotencyKey.of(UUID.fromString(TEXT));

    @Test
    void bothValuesHaveTheFormOfTheSpecification() {
        assertEquals(
                "b568d47f92c090a91ef7d74612a7a6f435dec7380c1592e044598d8218e9fb9a",
                Vectors.HEX.formatHex(KEY.hash()));
        assertEquals(
                "18732569e7fccb7fb1c760030420c1be84dec7e9555ba17a44c77643bc873a8f",
                check(PATH, "{\"year\":1970}"));
        assertEquals(
                "ded2edf86af148538cebd299eeedbb0b543bfde812305a9287e83ab7746484cd",
                check(PATH, ""));
    }

    /** Else one request could pass as the other. */
    @Test
    void pathAndBodyDoNotFlowIntoEachOther() {
        assertFalse(check(PATH, "TEST").equals(check(PATH + "TEST", "")));
        assertThrows(IllegalArgumentException.class, () -> check(PATH + "\0TEST", ""));
    }

    @Test
    void itsTextShowsNothing() {
        assertEquals("IdempotencyKey", KEY.toString());
    }

    private static String check(String path, String body) {
        return Vectors.HEX.formatHex(KEY.bodyCheck(path, body.getBytes(StandardCharsets.UTF_8)));
    }
}
