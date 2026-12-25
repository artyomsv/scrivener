package docvault.gateway;

import java.io.OutputStream;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A new request body. One growing array would need the memory of the body three times. */
final class BytePieces extends OutputStream {

    private final List<byte[]> pieces = new ArrayList<>();
    private long size;

    @Override
    public void write(int single) {
        write(new byte[] {(byte) single}, 0, 1);
    }

    @Override
    public void write(byte[] source, int offset, int length) {
        pieces.add(Arrays.copyOfRange(source, offset, offset + length));
        size += length;
    }

    /** With a length: a provider can refuse a body without one. */
    BodyPublisher publisher() {
        return BodyPublishers.fromPublisher(BodyPublishers.ofByteArrays(pieces), size);
    }
}
