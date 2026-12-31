package docvault.stack;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Packs bytes for the tests of the search. */
final class Packed {

    private Packed() {}

    static byte[] gzip(byte[] content) {
        return written(target -> {
            try (GZIPOutputStream gzip = new GZIPOutputStream(target)) {
                gzip.write(content);
            }
        });
    }

    static byte[] zlib(byte[] content) {
        return written(target -> {
            try (DeflaterOutputStream deflate = new DeflaterOutputStream(target)) {
                deflate.write(content);
            }
        });
    }

    /** With a small packed file before, so the content is not at the start. */
    static byte[] zip(byte[] content) {
        return written(target -> {
            try (ZipOutputStream zip = new ZipOutputStream(target)) {
                zip.putNextEntry(new ZipEntry("TEST-1.txt"));
                zip.write("TEST".repeat(100).getBytes(UTF_8));
                zip.putNextEntry(new ZipEntry("TEST-2.txt"));
                zip.write(content);
            }
        });
    }

    /** Only this content. Java writes it as a stream, with the sizes behind it. */
    static byte[] zipOfOne(byte[] content) {
        return written(target -> {
            try (ZipOutputStream zip = new ZipOutputStream(target)) {
                zip.putNextEntry(new ZipEntry("TEST.txt"));
                zip.write(content);
            }
        });
    }

    static byte[] stored(byte[] content) {
        CRC32 sum = new CRC32();
        sum.update(content);
        ZipEntry entry = new ZipEntry("TEST.txt");
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(content.length);
        entry.setCrc(sum.getValue());
        return written(target -> {
            try (ZipOutputStream zip = new ZipOutputStream(target)) {
                zip.putNextEntry(entry);
                zip.write(content);
            }
        });
    }

    /** Good deflate data, then a block of a kind that does not exist. */
    static byte[] damagedZlib(byte[] content) {
        Deflater deflater = new Deflater();
        byte[] packed = new byte[content.length + 100];
        deflater.setInput(content);
        int size = deflater.deflate(packed, 0, packed.length, Deflater.SYNC_FLUSH);
        deflater.end();
        packed[size] = 7;
        return Arrays.copyOf(packed, size + 1);
    }

    static byte[] join(byte[]... parts) {
        return written(target -> {
            for (byte[] part : parts) {
                target.write(part);
            }
        });
    }

    private interface Writer {
        void write(OutputStream target) throws IOException;
    }

    private static byte[] written(Writer writer) {
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        try {
            writer.write(target);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return target.toByteArray();
    }
}
