package docvault.crypto;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Opens a locked stream, part by part. Each byte that comes out is from a part that was checked,
 * but a later part can still be wrong or missing. So the content is only whole when {@link
 * #isComplete()} is true. A reader that stores the content waits for this.
 */
public final class OpeningInput extends InputStream {

    private enum Phase {
        OPEN,
        COMPLETE,
        BROKEN
    }

    private final Source source;

    private final InputStream opening;

    private long given;

    private Phase phase = Phase.OPEN;

    /** Reads the format version and the suite. */
    OpeningInput(KeyBytes key, InputStream source, LockContext context)
            throws NotOpened, IOException {
        byte[] head = source.readNBytes(Suite1.HEAD_SIZE);
        if (head.length < Suite1.HEAD_SIZE) {
            throw new NotOpened(NotOpened.Reason.NOT_OPENED);
        }
        if (head[0] != Suite1.FORMAT_VERSION || head[1] != Suite1.SUITE) {
            throw new NotOpened(NotOpened.Reason.UNKNOWN_FORMAT);
        }
        this.source = new Source(source);
        opening = AesGcmStream.open(key, this.source, CheckData.of(context));
    }

    /**
     * True after the last part was checked and a read gave the end (-1). After a fault it never
     * becomes true.
     */
    public boolean isComplete() {
        return phase == Phase.COMPLETE;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : Byte.toUnsignedInt(one[0]);
    }

    /** Throws {@link StreamNotOpened} at the first wrong part. Nothing comes out after a fault. */
    @Override
    public int read(byte[] target, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, target.length);
        if (phase == Phase.BROKEN) {
            throw new IOException("The stream is closed or had a fault");
        }
        if (length == 0) {
            return 0;
        }
        if (phase == Phase.COMPLETE) {
            return -1;
        }
        // It stays broken after a fault. A second try could read past the missing bytes.
        phase = Phase.BROKEN;
        int size = openNext(target, offset, length);
        if (size < 0) {
            requireSizeOfContent();
            phase = Phase.COMPLETE;
            return -1;
        }
        given += size;
        phase = Phase.OPEN;
        return size;
    }

    /** Closes the source. A stream that was not complete stays so. */
    @Override
    public void close() throws IOException {
        if (phase == Phase.OPEN) {
            phase = Phase.BROKEN;
        }
        source.close();
    }

    private int openNext(byte[] target, int offset, int length) throws IOException {
        try {
            return opening.read(target, offset, length);
        } catch (IOException e) {
            if (source.failed) {
                throw e;
            }
            throw new StreamNotOpened();
        }
    }

    /** Content of one size has a stream of one size (part 01, section 5, reading rule 5). */
    private void requireSizeOfContent() throws StreamNotOpened {
        if (source.size != AesGcmStream.size(given)) {
            throw new StreamNotOpened();
        }
    }

    /** Counts the bytes, and knows a fault of the source from a wrong part. */
    private static final class Source extends FilterInputStream {

        private long size;

        private boolean failed;

        Source(InputStream source) {
            super(source);
        }

        /** Tink calls only this method. */
        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            try {
                int read = in.read(target, offset, length);
                size += Math.max(read, 0);
                return read;
            } catch (IOException e) {
                failed = true;
                throw e;
            }
        }
    }
}
