package docvault.service.document;

import docvault.service.document.UploadContentV1.MediaType;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/**
 * The type of a file by its first bytes (docs/spec/05, section 3.1). It parses nothing. The full
 * test of the type runs in the sandbox.
 */
final class FirstBytes {

    /** So many bytes are enough for each type. */
    static final int MOST = 1024;

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /** Other bytes can stand before it. */
    private static final String PDF = "%PDF-";

    private FirstBytes() {}

    /**
     * Empty for a type that is not permitted.
     *
     * @param first the first {@link #MOST} bytes, or the whole file when it is shorter
     */
    static Optional<MediaType> typeOf(byte[] first) {
        if (startsWith(first, JPEG)) {
            return Optional.of(MediaType.JPEG);
        }
        if (startsWith(first, PNG)) {
            return Optional.of(MediaType.PNG);
        }
        return new String(first, StandardCharsets.ISO_8859_1).contains(PDF)
                ? Optional.of(MediaType.PDF)
                : Optional.empty();
    }

    private static boolean startsWith(byte[] file, byte[] mark) {
        return file.length >= mark.length
                && Arrays.equals(file, 0, mark.length, mark, 0, mark.length);
    }
}
