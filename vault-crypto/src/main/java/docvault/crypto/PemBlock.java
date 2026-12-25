package docvault.crypto;

import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads one block of a PEM text, as OpenSSL writes it. */
final class PemBlock {

    private PemBlock() {}

    /** The content of the only block of this type. No message holds a part of the text. */
    static byte[] read(String text, String type) {
        Matcher block =
                Pattern.compile(
                                "-----BEGIN "
                                        + type
                                        + "-----([A-Za-z0-9+/=\\s]+)-----END "
                                        + type
                                        + "-----")
                        .matcher(text);
        if (!block.find()) {
            throw new IllegalArgumentException("The text has no block " + type);
        }
        String content = block.group(1);
        if (block.find()) {
            throw new IllegalArgumentException("The text has more than one block " + type);
        }
        return Base64.getMimeDecoder().decode(content);
    }
}
