package docvault.stack;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * All values of 16 to 64 bytes in a stolen copy that could be a key: each text and each word of it,
 * as it is and after hexadecimal or Base64 decoding (part 10, section 7.2, step 4).
 */
final class StolenValues {

    private static final int SHORTEST = 16;

    private static final int LONGEST = 64;

    private static final Pattern NO_WORD = Pattern.compile("[^A-Za-z0-9+/=_-]+");

    /** In a line "NAME=value" the value begins after this sign, and Base64 can end with it. */
    private static final Pattern NAME_OR_END = Pattern.compile("=+");

    private static final Pattern NO_HEX = Pattern.compile("[-_:]|^\\\\x");

    private final Set<ByteBuffer> values = new HashSet<>();

    /** The files that init.sh made, and all rows. */
    static StolenValues of(Path folder, List<StolenRow> rows) throws IOException {
        StolenValues found = new StolenValues();
        try (Stream<Path> secrets = Files.walk(folder.resolve("secrets"))) {
            for (Path file : secrets.filter(Files::isRegularFile).toList()) {
                found.add(Files.readString(file, ISO_8859_1));
            }
        }
        found.add(Files.readString(folder.resolve(".env"), UTF_8));
        for (StolenRow row : rows) {
            row.cells().values().forEach(found::add);
        }
        return found;
    }

    void add(String text) {
        addForms(text.strip());
        NO_WORD.splitAsStream(text)
                .forEach(word -> {
                    addForms(word);
                    NAME_OR_END.splitAsStream(word).forEach(this::addForms);
                });
    }

    private void addForms(String text) {
        // A longer text is no key in any form, and its words come on their own.
        if (text.length() > 4 * LONGEST) {
            return;
        }
        addValue(text.getBytes(UTF_8));
        String hex = NO_HEX.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("");
        if (hex.length() % 2 == 0 && hex.chars().allMatch(HexFormat::isHexDigit)) {
            addValue(HexFormat.of().parseHex(hex));
        }
        for (Base64.Decoder decoder : List.of(Base64.getDecoder(), Base64.getUrlDecoder())) {
            try {
                addValue(decoder.decode(text));
            } catch (IllegalArgumentException e) {
                // It is no Base64.
            }
        }
    }

    private void addValue(byte[] value) {
        if (value.length >= SHORTEST && value.length <= LONGEST) {
            values.add(ByteBuffer.wrap(value));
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
