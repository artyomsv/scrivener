package docvault.service.document;

import io.vertx.core.Context;
import io.vertx.core.Vertx;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;

/** Trial. */
final class PacedOutput extends FilterOutputStream {

    static volatile boolean on;

    private final Context connection = Vertx.currentContext();

    PacedOutput(OutputStream browser) {
        super(browser);
    }

    @Override
    public void write(byte[] bytes, int offset, int count) throws IOException {
        out.write(bytes, offset, count);
        if (on) {
            CountDownLatch taken = new CountDownLatch(1);
            connection.runOnContext(ignored -> taken.countDown());
            try {
                taken.await();
            } catch (InterruptedException e) {
                throw new InterruptedIOException(e.getMessage());
            }
        }
    }
}
