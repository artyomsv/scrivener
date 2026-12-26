package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.util.Base64;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Tag("search")
@Covers({"NFR-03", "NFR-62"})
class MarkerFormsTest {

    @Test
    void aTextHasTwoNormalFormsAndThreeKindsOfLetters() {
        assertEquals(
                Set.of(
                        "TEST-\u00c4b",
                        "TEST-A\u0308b",
                        "test-\u00e4b",
                        "test-a\u0308b",
                        "TEST-\u00c4B",
                        "TEST-A\u0308B"),
                Set.copyOf(MarkerForms.texts("TEST-\u00c4b").values()));
    }

    @Test
    void aTextHasThreeEncodings() {
        assertAll(
                () -> assertEquals("41e282ac", hex("UTF-8")),
                () -> assertEquals("4100ac20", hex("UTF-16LE")),
                () -> assertEquals("004120ac", hex("UTF-16BE")));
    }

    private static String hex(String encoding) {
        byte[] bytes = MarkerForms.encodings("A\u20ac").get(encoding);
        return new String(MarkerForms.writings(bytes).get("hex"), UTF_8);
    }

    /** The values come from the command base64 with 0, 1 and 2 letters before the text. */
    @Test
    void theBytesAreAlsoWrittenAsHexListAndBase64() {
        assertEquals(
                Set.of(
                        "plain=TEST>>?>",
                        "hex=544553543e3e3f3e",
                        "HEX=544553543E3E3F3E",
                        "hex with spaces=54 45 53 54 3e 3e 3f 3e",
                        "HEX with spaces=54 45 53 54 3E 3E 3F 3E",
                        "list=84, 69, 83, 84, 62, 62, 63, 62",
                        "Base64 0=VEVTVD4+Pz",
                        "Base64url 0=VEVTVD4-Pz",
                        "Base64 1=RFU1Q+Pj8+",
                        "Base64url 1=RFU1Q-Pj8-",
                        "Base64 2=URVNUPj4/P",
                        "Base64url 2=URVNUPj4_P"),
                MarkerForms.writings("TEST>>?>".getBytes(UTF_8)).entrySet().stream()
                        .map(entry -> entry.getKey() + "=" + new String(entry.getValue(), UTF_8))
                        .collect(Collectors.toCollection(TreeSet::new)));
    }

    /** Also when other bytes stand after the marker, and for each length of the marker. */
    @ParameterizedTest
    @ValueSource(strings = {"CANARY-test-1", "CANARY-test-12", "CANARY-test-123"})
    void eachPositionInBase64IsAForm(String text) {
        Set<String> forms =
                MarkerForms.of(new Marker("test", text)).stream()
                        .map(form -> new String(form.bytes(), UTF_8))
                        .collect(Collectors.toSet());
        for (int before = 0; before < 6; before++) {
            for (int after = 0; after < 3; after++) {
                String all = "x".repeat(before) + text + "y".repeat(after);
                String written = Base64.getEncoder().encodeToString(all.getBytes(UTF_8));

                assertTrue(forms.stream().anyMatch(written::contains), written);
            }
        }
    }

    @Test
    void aMarkerIsLongAndNew() {
        Marker marker = Marker.fresh("test");

        assertTrue(marker.text().matches("CANARY-test-[0-9a-f]{16}"), marker.text());
        assertNotEquals(marker, Marker.fresh("test"));
        assertThrows(IllegalArgumentException.class, () -> new Marker("test", "TEST-123456"));
    }
}
