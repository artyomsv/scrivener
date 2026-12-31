package docvault.service.web;

import io.vertx.core.Context;
import io.vertx.core.Vertx;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;

/**
 * The body of a large answer, for a client that can be slower than we are (part 05, section 4).
 *
 * <p>The stream of Quarkus gives each write to the thread of the connection as a task. Only this
 * thread finds out that the queue to the client is full, so until its turn comes the stream takes
 * any number of bytes. This class ends a write only when the thread has done it. Then the stream
 * knows about the full queue before the next part comes, and waits.
 */
public final class PacedOutput extends FilterOutputStream {

    private final Context connection;

    /** Only for the thread of a request, because the connection comes from it. */
    public PacedOutput(OutputStream answer) {
        super(answer);
        connection = Objects.requireNonNull(Vertx.currentContext(), "no request");
    }

    /** Else {@link FilterOutputStream} gives the byte on without a wait. */
    @Override
    public void write(int value) throws IOException {
        write(new byte[] {(byte) value}, 0, 1);
    }

    @Override
    public void write(byte[] bytes, int offset, int count) throws IOException {
        out.write(bytes, offset, count);
        awaitConnection();
    }

    private void awaitConnection() throws InterruptedIOException {
        CountDownLatch turn = new CountDownLatch(1);
        connection.runOnContext(ignored -> turn.countDown());
        try {
            turn.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("stopped while the client was slow");
        }
    }
}
