package docvault.crypto;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.zip.CRC32C;

/**
 * Locks 50 MB and opens them again at the same time, in one thread. StreamMemoryTest starts it in
 * an own Java with a small heap, with a use and an empty folder. It prints what it saw.
 */
final class StreamMemoryProgram {

    /** What happens to the opened content. The last two are planted faults. */
    enum Use {
        DROP,
        KEEP_ALL,
        WRITE_A_FILE
    }

    static final long SIZE = 50L * 1024 * 1024;

    /** Linux counts here all bytes that this process gave to a write call. */
    private static final Path COUNTERS = Path.of("/proc/self/io");

    private StreamMemoryProgram() {}

    public static void main(String[] arguments) throws IOException, NotOpened {
        Suite1 suite = new Suite1();
        CRC32C opened = new CRC32C();
        long before = writtenBytes();
        try (KeyBytes key = KeyBytes.random();
                Locked locked = new Locked(suite, key);
                OpeningInput stream = suite.openStream(key, locked, Streams.CONTEXT);
                OutputStream target = target(Use.valueOf(arguments[0]), Path.of(arguments[1]))) {
            byte[] step = new byte[65_536];
            long size = 0;
            for (int read = stream.read(step); read >= 0; read = stream.read(step)) {
                opened.update(step, 0, read);
                target.write(step, 0, read);
                size += read;
            }
            long written = writtenBytes() - before;
            System.out.println("complete: " + stream.isComplete());
            System.out.println("size: " + size);
            System.out.println("same: " + (opened.getValue() == locked.content.getValue()));
            System.out.println("written: " + written);
        }
    }

    private static OutputStream target(Use use, Path folder) throws IOException {
        return switch (use) {
            case DROP -> OutputStream.nullOutputStream();
            case KEEP_ALL -> new ByteArrayOutputStream();
            case WRITE_A_FILE ->
                    Files.newOutputStream(
                            Files.createTempFile(folder, "TEST-", ".bin"),
                            StandardOpenOption.DELETE_ON_CLOSE);
        };
    }

    private static long writtenBytes() throws IOException {
        if (!Files.exists(COUNTERS)) {
            return 0;
        }
        return Files.readAllLines(COUNTERS).stream()
                .filter(line -> line.startsWith("wchar: "))
                .mapToLong(line -> Long.parseLong(line.substring("wchar: ".length())))
                .findFirst()
                .orElseThrow();
    }

    /** Locks the next piece of the content only when the reader needs it. */
    private static final class Locked extends InputStream {

        private final CRC32C content = new CRC32C();

        private final ByteArrayOutputStream target = new ByteArrayOutputStream();

        private final LockingOutput stream;

        private final byte[] piece = new byte[65_536];

        private long left = SIZE;

        private boolean finished;

        private ByteArrayInputStream ready = new ByteArrayInputStream(new byte[0]);

        Locked(Suite1 suite, KeyBytes key) throws IOException {
            stream = suite.lockStream(key, target, Streams.CONTEXT);
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : Byte.toUnsignedInt(one[0]);
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            while (ready.available() == 0 && !finished) {
                lockNext();
                ready = new ByteArrayInputStream(target.toByteArray());
                target.reset();
            }
            return ready.read(bytes, offset, length);
        }

        private void lockNext() throws IOException {
            if (left == 0) {
                stream.finish();
                finished = true;
                return;
            }
            int size = (int) Math.min(piece.length, left);
            Arrays.fill(piece, (byte) (left / piece.length));
            stream.write(piece, 0, size);
            content.update(piece, 0, size);
            left -= size;
        }

        @Override
        public void close() throws IOException {
            stream.close();
        }
    }
}
