package docvault.service.storage;

import docvault.crypto.KeyBytes;
import docvault.crypto.LockContext;
import docvault.crypto.LockingOutput;
import docvault.crypto.PaddingFrame;
import docvault.crypto.Suite1;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * The locked form of a content, made while somebody reads it (docs/spec/05, section 3.4). It puts
 * the padding frame around the content and holds one locked part of 1 MiB in memory, never more. It
 * does not close the source.
 */
final class LockingInputStream extends InputStream {

    private static final Suite1 SUITE = new Suite1();

    private static final int STEP = 64 * 1024;

    private static final byte[] ZEROS = new byte[STEP];

    private final InputStream source;
    private final Locked locked = new Locked();
    private final LockingOutput locking;
    private final byte[] step = new byte[STEP];
    private long contentLeft;
    private long zerosLeft;
    private boolean isFinished;
    private boolean isBroken;

    /**
     * Reads nothing yet, and needs the key only here.
     *
     * @param contentBytes the source must have exactly this size
     */
    LockingInputStream(InputStream source, long contentBytes, KeyBytes key, LockContext context)
            throws IOException {
        this.source = source;
        byte[] head = PaddingFrame.head(contentBytes);
        contentLeft = contentBytes;
        zerosLeft = PaddingFrame.sizeFor(contentBytes) - head.length - contentBytes;
        locking = SUITE.lockStream(key, locked, context);
        locking.write(head);
    }

    /** The size of the whole stream for a content of this size. */
    static long sizeFor(long contentBytes) {
        return SUITE.lockedStreamSize(PaddingFrame.sizeFor(contentBytes));
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) == -1 ? -1 : Byte.toUnsignedInt(one[0]);
    }

    @Override
    public int read(byte[] target, int offset, int count) throws IOException {
        Objects.checkFromIndexSize(offset, count, target.length);
        if (isBroken) {
            throw new IOException("the source had a fault");
        }
        if (count == 0) {
            return 0;
        }
        // It stays broken after a fault. Else a second try would lock a content with a gap.
        isBroken = true;
        while (locked.isEmpty() && !isFinished) {
            lockNext();
        }
        isBroken = false;
        return locked.take(target, offset, count);
    }

    private void lockNext() throws IOException {
        if (contentLeft > 0) {
            int got = source.read(step, 0, (int) Math.min(STEP, contentLeft));
            if (got < 1) {
                throw new IOException("the source is too short");
            }
            locking.write(step, 0, got);
            contentLeft -= got;
        } else if (zerosLeft > 0) {
            int count = (int) Math.min(STEP, zerosLeft);
            locking.write(ZEROS, 0, count);
            zerosLeft -= count;
        } else {
            // Without its last part, a stream does not open.
            if (source.read() != -1) {
                throw new IOException("the source is too long");
            }
            locking.finish();
            isFinished = true;
        }
    }

    /** The locked bytes that nobody has read yet. */
    private static final class Locked extends ByteArrayOutputStream {

        private int taken;

        boolean isEmpty() {
            return taken == count;
        }

        /** Gives -1 when it is empty. */
        int take(byte[] target, int offset, int most) {
            if (isEmpty()) {
                return -1;
            }
            int size = Math.min(most, count - taken);
            System.arraycopy(buf, taken, target, offset, size);
            taken += size;
            if (isEmpty()) {
                reset();
                taken = 0;
            }
            return size;
        }
    }
}
