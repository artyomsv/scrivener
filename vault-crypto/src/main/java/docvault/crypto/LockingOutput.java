package docvault.crypto;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Locks all that is written, part by part. The caller calls {@link #finish()} after the last byte,
 * and only then does the target hold a stream that opens.
 *
 * <p>{@link #close()} alone is no end, because {@code try} closes after a fault of the source too.
 * It throws, and the caller throws the target away.
 */
public final class LockingOutput extends OutputStream {

    private enum Phase {
        OPEN,
        FINISHED,
        BROKEN,
        CLOSED
    }

    private final OutputStream target;

    private final OutputStream locking;

    private Phase phase = Phase.OPEN;

    LockingOutput(KeyBytes key, OutputStream target, LockContext context) throws IOException {
        this.target = target;
        target.write(Suite1.FORMAT_VERSION);
        target.write(Suite1.SUITE);
        locking = AesGcmStream.lock(key, new KeptOpen(target), CheckData.of(context));
    }

    @Override
    public void write(int value) throws IOException {
        write(new byte[] {(byte) value}, 0, 1);
    }

    @Override
    public void write(byte[] content, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, content.length);
        requireOpen();
        // It stays broken when the target fails: nobody knows what the target took.
        phase = Phase.BROKEN;
        locking.write(content, offset, length);
        phase = Phase.OPEN;
    }

    /** Writes the last part. The target stays open. */
    public void finish() throws IOException {
        requireOpen();
        phase = Phase.BROKEN;
        locking.close();
        phase = Phase.FINISHED;
    }

    /** Closes the target. Throws when the stream has no end, because it does not open then. */
    @Override
    public void close() throws IOException {
        if (phase == Phase.CLOSED) {
            return;
        }
        Phase before = phase;
        phase = Phase.CLOSED;
        target.close();
        if (before != Phase.FINISHED) {
            throw new IOException("The stream was closed without an end");
        }
    }

    private void requireOpen() throws IOException {
        if (phase != Phase.OPEN) {
            throw new IOException("The stream takes nothing more: " + phase);
        }
    }

    /** The last part and the closing of the target are two steps. */
    private static final class KeptOpen extends FilterOutputStream {

        KeptOpen(OutputStream target) {
            super(target);
        }

        /** Without this method, each byte is an own call. */
        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            out.write(bytes, offset, length);
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }
}
