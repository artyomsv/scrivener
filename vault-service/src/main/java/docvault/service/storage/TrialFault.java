package docvault.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Trial, never merge: faults that a file in /tmp switches on. */
public final class TrialFault {

    private TrialFault() {}

    public static boolean isOn(String name) {
        return Files.exists(Path.of("/tmp/TEST-fault-" + name));
    }

    /** Writes what goes through into a file without a name. */
    public static InputStream kept(InputStream content) {
        try {
            Path file = Files.createTempFile("TEST-kept", "");
            OutputStream copy = Files.newOutputStream(file, StandardOpenOption.WRITE);
            Files.delete(file);
            return new Kept(content, copy);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final class Kept extends InputStream {

        private final InputStream content;
        private final OutputStream copy;

        Kept(InputStream content, OutputStream copy) {
            this.content = content;
            this.copy = copy;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] target, int offset, int count) throws IOException {
            int got = content.read(target, offset, count);
            if (got > 0) {
                copy.write(target, offset, got);
            }
            return got;
        }

        @Override
        public void close() throws IOException {
            copy.close();
            content.close();
        }
    }
}
