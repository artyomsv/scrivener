package docvault.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

/** The content of one file while it arrives. It gives exactly the announced length, or a fault. */
final class OpenedObject extends InputStream {

    private final ResponseInputStream<GetObjectResponse> body;
    private long left;

    private OpenedObject(ResponseInputStream<GetObjectResponse> body, long length) {
        this.body = body;
        this.left = length;
    }

    /** An answer without a length is refused too. It must not look like a small file. */
    static OpenedObject of(ResponseInputStream<GetObjectResponse> body, long maxBytes) {
        Long length = body.response().contentLength();
        if (length == null || length < 0 || length > maxBytes) {
            body.abort();
            boolean isTooLarge = length != null && length > maxBytes;
            throw new ObjectStoreException(isTooLarge ? StoreFault.TOO_LARGE : StoreFault.OTHER);
        }
        return new OpenedObject(body, length);
    }

    @Override
    public int read() {
        byte[] one = new byte[1];
        return read(one, 0, 1) == -1 ? -1 : Byte.toUnsignedInt(one[0]);
    }

    @Override
    public int read(byte[] target, int offset, int count) {
        Objects.checkFromIndexSize(offset, count, target.length);
        if (count == 0) {
            return 0;
        }
        if (left == 0) {
            return -1;
        }
        int got = fromServer(target, offset, (int) Math.min(count, left));
        left -= got;
        return got;
    }

    private int fromServer(byte[] target, int offset, int count) {
        int got;
        try {
            got = body.read(target, offset, count);
        } catch (IOException | RuntimeException e) {
            throw StoreFaults.named(e);
        }
        if (got < 1) {
            throw new ObjectStoreException(StoreFault.UNREACHABLE);
        }
        return got;
    }

    /** The normal close of the library first loads all that is left. So an early end cuts. */
    @Override
    public void close() {
        if (left > 0) {
            body.abort();
            return;
        }
        try {
            body.close();
        } catch (IOException | RuntimeException e) {
            throw StoreFaults.named(e);
        }
    }
}
