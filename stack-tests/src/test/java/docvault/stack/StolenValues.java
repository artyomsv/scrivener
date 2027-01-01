package docvault.stack;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * All values of a stolen copy that could be a key or the input of one: each text and each word of
 * it, as it is and after hexadecimal or Base64 decoding (part 10, section 7.2, step 4). A value has
 * no largest size, because HKDF makes a key of each size. A key in the middle of a longer value is
 * found only in a key file.
 */
final class StolenValues {

    private static final int SHORTEST = 16;

    private static final int KEY = 32;

    private static final Pattern NO_WORD = Pattern.compile("[^A-Za-z0-9+/=_-]+");

    /** In a line "NAME=value" the value begins after this sign, and Base64 can end with it. */
    private static final Pattern NAME_OR_END = Pattern.compile("=+");

    /** Base64 can hold a slash, and in an address or a path it ends a word. */
    private static final Pattern NAME_OR_PATH = Pattern.compile("[=/]+");

    private static final Pattern NO_HEX = Pattern.compile("[-_:]|^\\\\x");

    /** The Base64 text of a key file, which has more than one line. */
    private static final Pattern PEM = Pattern.compile("-----BEGIN [^-]+-----([^-]+)-----END");

    private static final Pattern SPACE = Pattern.compile("\\s+");

    private final Set<ByteBuffer> values = new HashSet<>();

    void add(String text) {
        add(text.getBytes(UTF_8));
    }

    /** A content that is a key itself, or a text with keys. */
    void add(byte[] content) {
        addValue(content);
        if (content.length > 0 && content[content.length - 1] == '\n') {
            addValue(Arrays.copyOf(content, content.length - 1));
        }
        // Each byte is one letter here, so no byte changes.
        String text = new String(content, ISO_8859_1);
        addForms(text.strip());
        PEM.matcher(text)
                .results()
                .forEach(file -> addForms(SPACE.matcher(file.group(1)).replaceAll("")));
        NO_WORD.splitAsStream(text)
                .forEach(word -> {
                    addForms(word);
                    NAME_OR_END.splitAsStream(word).forEach(this::addForms);
                    NAME_OR_PATH.splitAsStream(word).forEach(this::addForms);
                });
    }

    private void addForms(String text) {
        addValue(text.getBytes(ISO_8859_1));
        String hex = NO_HEX.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
        if (hex.length() % 2 == 0 && hex.chars().allMatch(HexFormat::isHexDigit)) {
            addDecoded(HexFormat.of().parseHex(hex));
        }
        for (Base64.Decoder decoder : List.of(Base64.getDecoder(), Base64.getUrlDecoder())) {
            try {
                addDecoded(decoder.decode(text));
            } catch (IllegalArgumentException e) {
                // It is no Base64.
            }
        }
    }

    /** The file of a private key holds the 32 bytes after their type and their length. */
    private void addDecoded(byte[] value) {
        addValue(value);
        for (int at = 2; at + KEY <= value.length; at++) {
            if (value[at - 2] == 4 && value[at - 1] == KEY) {
                addValue(Arrays.copyOfRange(value, at, at + KEY));
            }
        }
    }

    /** A key can also stand at the start or at the end of a longer value. */
    private void addValue(byte[] value) {
        if (value.length < SHORTEST) {
            return;
        }
        values.add(ByteBuffer.wrap(value));
        if (value.length > KEY) {
            values.add(ByteBuffer.wrap(Arrays.copyOf(value, KEY)));
            values.add(
                    ByteBuffer.wrap(Arrays.copyOfRange(value, value.length - KEY, value.length)));
        }
    }

    int count() {
        return values.size();
    }

    /** Each one is a new array. */
    Stream<byte[]> all() {
        return values.stream().map(StolenValues::copy);
    }

    private static byte[] copy(ByteBuffer value) {
        byte[] bytes = new byte[value.remaining()];
        value.duplicate().get(bytes);
        return bytes;
    }
}
