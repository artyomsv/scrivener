package docvault.crypto;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Objects;

/** The content inside of a {@link PaddingFrame} that is a stream. */
final class UnwrappingInput extends InputStream {

    private static final int STEP = 8 * 1024;

    private final OpeningInput frame;

    private long contentLeft;

    private long zerosLeft;

    private boolean isChecked;

    private boolean isBroken;

    UnwrappingInput(OpeningInput frame, long frameSize) throws IOException {
        this.frame = frame;
        byte[] head = frame.readNBytes(PaddingFrame.HEAD_SIZE);
        if (head.length < PaddingFrame.HEAD_SIZE) {
            throw new StreamNotOpened();
        }
        contentLeft = ByteBuffer.wrap(head).getLong();
        if (!PaddingFrame.isFrame(contentLeft, frameSize)) {
            throw new StreamNotOpened();
        }
        zerosLeft = frameSize - PaddingFrame.HEAD_SIZE - contentLeft;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : Byte.toUnsignedInt(one[0]);
    }

    @Override
    public int read(byte[] target, int offset, int length) throws IOException {
        Objects.checkFromIndexSize(offset, length, target.length);
        if (isBroken) {
            throw new IOException("The stream is closed or had a fault");
        }
        if (length == 0) {
            return 0;
        }
        if (isChecked) {
            return -1;
        }
        // It stays broken after a fault, so nobody takes the rest for the whole content.
        isBroken = true;
        int size = contentLeft == 0 ? -1 : nextContent(target, offset, length);
        if (contentLeft == 0) {
            requireOnlyZeros();
            isChecked = true;
        }
        isBroken = false;
        return size;
    }

    private int nextContent(byte[] target, int offset, int length) throws IOException {
        int size = frame.read(target, offset, (int) Math.min(length, contentLeft));
        if (size < 0) {
            throw new StreamNotOpened();
        }
        contentLeft -= size;
        return size;
    }

    /** Reads to the end, because only then the last part of the stream was checked. */
    private void requireOnlyZeros() throws IOException {
        byte[] rest = new byte[STEP];
        for (int size = frame.read(rest); size >= 0; size = frame.read(rest)) {
            zerosLeft -= size;
            for (int at = 0; at < size; at++) {
                if (rest[at] != 0) {
                    throw new StreamNotOpened();
                }
            }
        }
        if (zerosLeft != 0) {
            throw new StreamNotOpened();
        }
    }

    @Override
    public void close() throws IOException {
        isBroken = true;
        frame.close();
    }
}
