package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** T-DOC-20: the ZIP of a part (docs/spec/05, sections 18.2 and 18.3). */
@Covers("FR-09")
class PartZipTest {

    /** With an umlaut and a sign that needs two places in UTF-16. */
    private static final String NAME = "originals/00001_TEST-Pr\u00E4mie-\uD83D\uDCC4.pdf";

    private static final long FOUR_GIGABYTES = 1L << 32;

    private final ByteArrayOutputStream target = new ByteArrayOutputStream();

    private static void add(PartZip zip, String name, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        zip.begin(name);
        zip.write(bytes, bytes.length);
        zip.end();
    }

    @Test
    void theNamesAreInUtf8AndTheListOfHashesToo(@TempDir Path folder) throws Exception {
        try (PartZip zip = new PartZip(target)) {
            add(zip, NAME, "TEST");
            add(zip, "originals/00002_TEST.pdf", "");
            zip.finish();
        }

        TestZip opened = TestZip.of(target.toByteArray());

        assertEquals(List.of(NAME, "originals/00002_TEST.pdf", "SHA256SUMS"), opened.names());
        assertEquals("TEST", opened.text(NAME));
        opened.assertSums();
        assertEquals("", UnzipTool.checked(target.toByteArray(), folder));
        // The known hash of nothing, so the test does not only compare Java with Java.
        assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
                        + "  originals/00002_TEST.pdf",
                opened.text("SHA256SUMS").lines().toList().getLast());
    }

    /** What is left after a fault must never look like a good file. */
    @Test
    void aZipWithoutItsEndDoesNotOpen(@TempDir Path folder) throws Exception {
        try (PartZip zip = new PartZip(target)) {
            add(zip, NAME, "TEST".repeat(100_000));
        }

        assertTrue(target.size() > 300_000, "the first bytes went out");
        assertThrows(IOException.class, () -> TestZip.of(target.toByteArray()));
        assertNotEquals("", UnzipTool.checked(target.toByteArray(), folder));
    }

    /**
     * More than the 4 GB that a ZIP without ZIP64 can have: a file above the border, and one that
     * starts behind it. The disk only takes what is not zero.
     */
    @Test
    void aPartAboveFourGigabytesOpens(@TempDir Path folder) throws Exception {
        long size = FOUR_GIGABYTES + 1;
        Path file = folder.resolve("TEST-large.zip");
        try (RandomAccessFile disk = new RandomAccessFile(file.toFile(), "rw");
                PartZip zip = new PartZip(new WithoutZeros(disk))) {
            byte[] piece = new byte[PartZip.PIECE];
            zip.begin("originals/00001_TEST-large.pdf");
            for (long left = size; left > 0; left -= piece.length) {
                zip.write(piece, (int) Math.min(left, piece.length));
            }
            zip.end();
            add(zip, "originals/00002_TEST.pdf", "TEST");
            zip.finish();
            disk.setLength(Math.max(disk.length(), disk.getFilePointer()));
        }

        try (ZipFile opened = new ZipFile(file.toFile())) {
            ZipEntry large = opened.getEntry("originals/00001_TEST-large.pdf");
            assertEquals(size, large.getSize());
            try (InputStream last =
                    opened.getInputStream(opened.getEntry("originals/00002_TEST.pdf"))) {
                assertEquals("TEST", new String(last.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertEquals("", UnzipTool.tested(file));
    }

    /** Jumps over the pieces that are zero, so the system keeps no place for them. */
    private static final class WithoutZeros extends OutputStream {

        private static final byte[] ZEROS = new byte[PartZip.PIECE];

        private final RandomAccessFile disk;

        WithoutZeros(RandomAccessFile disk) {
            this.disk = disk;
        }

        @Override
        public void write(int value) throws IOException {
            disk.write(value);
        }

        @Override
        public void write(byte[] bytes, int offset, int count) throws IOException {
            boolean isZero =
                    count <= ZEROS.length
                            && Arrays.equals(bytes, offset, offset + count, ZEROS, 0, count);
            if (isZero) {
                disk.seek(disk.getFilePointer() + count);
            } else {
                disk.write(bytes, offset, count);
            }
        }
    }
}
