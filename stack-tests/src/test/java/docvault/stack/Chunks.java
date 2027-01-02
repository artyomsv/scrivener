package docvault.stack;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/**
 * The content of an answer without a length, as HTTP/1.1 sends it: in chunks, each with its size
 * before it, and an empty one at the end. An answer without this end is a fault, as in a browser.
 */
final class Chunks extends InputStream {

    private final InputStream answer;

    /** The bytes of this chunk that nobody has read. */
    private long left;

    private boolean isBegun;

    private boolean isOver;

    Chunks(InputStream answer) {
        this.answer = answer;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] target, int offset, int count) throws IOException {
        if (count == 0) {
            return 0;
        }
        if (left == 0 && !isOver) {
            openNext();
        }
        if (isOver) {
            return -1;
        }
        int got = answer.read(target, offset, Math.toIntExact(Math.min(count, left)));
        if (got < 0) {
            throw new EOFException("the answer ends in a chunk");
        }
        left -= got;
        return got;
    }

    private void openNext() throws IOException {
        if (isBegun) {
            line();
        }
        isBegun = true;
        left = Long.parseLong(line(), 16);
        if (left == 0) {
            line();
            isOver = true;
        }
    }

    private String line() throws IOException {
        StringBuilder line = new StringBuilder();
        for (int next = answer.read(); next != '\n'; next = answer.read()) {
            if (next < 0) {
                throw new EOFException("the answer ends before its last chunk");
            }
            line.append((char) next);
        }
        return line.toString().strip();
    }

    @Override
    public void close() throws IOException {
        answer.close();
    }
}
