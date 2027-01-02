package docvault.service.export;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** The planted fault of the trial. */
final class TestCopy extends FilterOutputStream {

    private static final long MOST = 4_000_000;

    private final OutputStream file;

    private long written;

    TestCopy(OutputStream browser) throws IOException {
        super(browser);
        file = Files.newOutputStream(Path.of("/tmp/TEST-part"));
    }

    @Override
    public void write(byte[] bytes, int from, int count) throws IOException {
        out.write(bytes, from, count);
        if (written < MOST) {
            file.write(bytes, from, count);
            file.flush();
            written += count;
        }
    }
}
