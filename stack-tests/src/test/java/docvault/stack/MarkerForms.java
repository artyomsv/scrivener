package docvault.stack;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_16BE;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.ByteBuffer;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * All forms in which a marker can stand in a place (part 10, section 7.2, step 3). Each text has
 * two Unicode normal forms, three kinds of letters and three encodings. The bytes of each stand
 * there as they are, as hexadecimal digits, as the list that Java makes of an array, or as Base64.
 */
final class MarkerForms {

    private MarkerForms() {}

    /** Two forms with the same bytes are one form, with the name of the first. */
    static Collection<MarkerForm> of(Marker marker) {
        Map<ByteBuffer, MarkerForm> forms = new LinkedHashMap<>();
        texts(marker.text())
                .forEach((textName, text) ->
                        encodings(text)
                                .forEach((encoding, bytes) ->
                                        writings(bytes)
                                                .forEach((writing, written) -> {
                                                    String name =
                                                            String.join(
                                                                    ", ", encoding, writing,
                                                                    textName);
                                                    forms.putIfAbsent(
                                                            ByteBuffer.wrap(written),
                                                            new MarkerForm(marker, name, written));
                                                })));
        return List.copyOf(forms.values());
    }

    static Map<String, String> texts(String text) {
        Map<String, String> letters = new LinkedHashMap<>();
        letters.put("as written", text);
        letters.put("lower case", text.toLowerCase(Locale.ROOT));
        letters.put("upper case", text.toUpperCase(Locale.ROOT));
        Map<String, String> texts = new LinkedHashMap<>();
        letters.forEach((name, value) -> {
            texts.put(name + ", NFC", Normalizer.normalize(value, Normalizer.Form.NFC));
            texts.put(name + ", NFD", Normalizer.normalize(value, Normalizer.Form.NFD));
        });
        return texts;
    }

    static Map<String, byte[]> encodings(String text) {
        Map<String, byte[]> encodings = new LinkedHashMap<>();
        encodings.put("UTF-8", text.getBytes(UTF_8));
        encodings.put("UTF-16LE", text.getBytes(UTF_16LE));
        encodings.put("UTF-16BE", text.getBytes(UTF_16BE));
        return encodings;
    }

    static Map<String, byte[]> writings(byte[] bytes) {
        Map<String, byte[]> writings = new LinkedHashMap<>();
        writings.put("plain", bytes);
        writings.put("hex", HexFormat.of().formatHex(bytes).getBytes(ISO_8859_1));
        writings.put("HEX", HexFormat.of().withUpperCase().formatHex(bytes).getBytes(ISO_8859_1));
        HexFormat spaced = HexFormat.ofDelimiter(" ");
        writings.put("hex with spaces", spaced.formatHex(bytes).getBytes(ISO_8859_1));
        writings.put(
                "HEX with spaces", spaced.withUpperCase().formatHex(bytes).getBytes(ISO_8859_1));
        String list = Arrays.toString(bytes);
        writings.put("list", list.substring(1, list.length() - 1).getBytes(ISO_8859_1));
        for (int position = 0; position < 3; position++) {
            writings.put("Base64 " + position, base64(Base64.getEncoder(), bytes, position));
            writings.put("Base64url " + position, base64(Base64.getUrlEncoder(), bytes, position));
        }
        return writings;
    }

    /**
     * Base64 writes three bytes as four characters, so the text depends on the number of bytes
     * before it. A character that also holds bits of a byte before or after the marker is left out.
     */
    private static byte[] base64(Base64.Encoder encoder, byte[] bytes, int before) {
        byte[] shifted = new byte[before + bytes.length];
        System.arraycopy(bytes, 0, shifted, before, bytes.length);
        int start = (before * 8 + 5) / 6;
        int end = shifted.length * 8 / 6;
        byte[] written = new byte[end - start];
        System.arraycopy(encoder.encode(shifted), start, written, 0, written.length);
        return written;
    }
}
