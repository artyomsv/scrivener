package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** The forms in which a server could keep a key. */
final class PlantedKey {

    private PlantedKey() {}

    static Map<String, byte[]> forms(byte[] key) {
        String hex = HexFormat.of().formatHex(key);
        String base64 = Base64.getEncoder().encodeToString(key);
        Map<String, byte[]> forms = new TreeMap<>();
        forms.put("raw", key);
        forms.put("raw with a line end", joined(key, new byte[] {'\n'}));
        forms.put("raw after an envelope", joined(new byte[] {1, 1}, key));
        forms.put("raw before another key", joined(key, random(32)));
        forms.put("key file", keyFile(key).getBytes(UTF_8));
        Map.of(
                        "hexadecimal", hex,
                        "column with bytes", "\\x" + hex,
                        "NAME=hexadecimal", "TEST_KEY=" + hex.toUpperCase(Locale.ROOT) + "\nTEST=1",
                        "hexadecimal in JSON", "{\"value\":\"" + hex + "\"}",
                        "Base64", base64,
                        "Base64 of an address", base64(key),
                        "NAME=Base64", "TEST_KEY=" + base64,
                        "Base64 in JSON", "{\"value\":\"" + base64 + "\"}")
                .forEach((form, text) -> forms.put(form, text.getBytes(UTF_8)));
        return forms;
    }

    /** The form of OpenSSL: the key is inside of a longer value, on more than one line. */
    private static String keyFile(byte[] key) {
        byte[] file = joined(random(34), joined(new byte[] {4, 32}, joined(key, random(70))));
        return "-----BEGIN TEST KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(file)
                + "\n-----END TEST KEY-----\n";
    }

    private static byte[] joined(byte[] first, byte[] second) {
        ByteArrayOutputStream both = new ByteArrayOutputStream();
        both.writeBytes(first);
        both.writeBytes(second);
        return both.toByteArray();
    }

    /** Without the signs at the end, as in an address or a cookie. */
    static String base64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static byte[] random(int size) {
        byte[] bytes = new byte[size];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }
}
