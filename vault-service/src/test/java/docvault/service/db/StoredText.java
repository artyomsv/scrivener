package docvault.service.db;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Looks for a text in the rows of {@link AllRows}. A column with bytes is Base64 there, in lines of
 * a fixed length, so readable bytes do not look like their text.
 */
public final class StoredText {

    private static final int BITS_OF_A_BYTE = 8;
    private static final int BITS_OF_A_CHARACTER = 6;

    /** After three bytes, Base64 starts again with a new character. */
    private static final int PLACES = 3;

    private StoredText() {}

    /** True when the text stands there as it is, or its bytes stand there as hex or Base64. */
    public static boolean isIn(String rows, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        String withoutLines = rows.replaceAll("\\s+", "");
        return rows.contains(text)
                || Stream.concat(
                                Stream.of(HexFormat.of().formatHex(bytes)),
                                IntStream.range(0, PLACES).mapToObj(place -> base64(bytes, place)))
                        .anyMatch(withoutLines::contains);
    }

    /** Only the characters that no neighbour of the text can change. */
    private static String base64(byte[] bytes, int before) {
        int size = before + bytes.length;
        byte[] moved = new byte[size];
        System.arraycopy(bytes, 0, moved, before, bytes.length);
        String encoded = Base64.getEncoder().withoutPadding().encodeToString(moved);
        int first = Math.ceilDiv(before * BITS_OF_A_BYTE, BITS_OF_A_CHARACTER);
        return encoded.substring(first, size * BITS_OF_A_BYTE / BITS_OF_A_CHARACTER);
    }
}
