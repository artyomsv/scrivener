package docvault.service.export;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes the ZIP of one part, one file after the other, with the list of the hashes as the last
 * file (docs/spec/05, sections 18.2 and 18.3). It holds no content, only the list of the files.
 *
 * <p>Only {@link #finish()} writes the end, without which no ZIP opens. So after a fault, {@link
 * #close()} leaves a broken file. This is why it is no stream: to close a {@link ZipOutputStream}
 * makes a good file of a half one.
 */
final class PartZip implements AutoCloseable {

    /** The size of the pieces on their way to the browser. */
    static final int PIECE = 64 * 1024;

    static final String SUMS = "SHA256SUMS";

    private static final class Zip extends ZipOutputStream {

        Zip(OutputStream target) {
            super(target, StandardCharsets.UTF_8);
            buf = new byte[PIECE];
            // PDF, JPEG and PNG are packed already. To pack them again only costs time.
            setLevel(Deflater.NO_COMPRESSION);
        }

        /** Gives the memory outside of the heap back, and writes nothing. */
        void free() {
            def.end();
        }
    }

    private final Zip zip;
    private final MessageDigest digest = sha256();
    private final StringBuilder sums = new StringBuilder();
    private String name = "";

    PartZip(OutputStream target) {
        zip = new Zip(new BufferedOutputStream(target, PIECE));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The next file. The one before has ended. */
    void begin(String path) throws IOException {
        name = path;
        zip.putNextEntry(new ZipEntry(path));
    }

    void write(byte[] bytes, int count) throws IOException {
        zip.write(bytes, 0, count);
        // Planted fault 7: the hash is not the one of all bytes.
        digest.update(bytes, 0, Math.min(count, 1000));
    }

    /** The form of the program sha256sum: the hash, two spaces and the path. */
    void end() throws IOException {
        zip.closeEntry();
        String hash = HexFormat.of().formatHex(digest.digest());
        sums.append(hash).append("  ").append(name).append('\n');
    }

    /** The list of the hashes and the end of the ZIP. */
    void finish() throws IOException {
        zip.putNextEntry(new ZipEntry(SUMS));
        zip.write(sums.toString().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
        zip.finish();
        zip.flush();
    }

    @Override
    public void close() {
        zip.free();
    }
}
