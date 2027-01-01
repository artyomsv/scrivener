package docvault.service.storage;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Counts the files that somebody reads from a {@link MemoryStore}, and can break one of them. */
public final class WatchedFiles {

    private final AtomicInteger opened = new AtomicInteger();

    private final AtomicInteger open = new AtomicInteger();

    /** For {@link MemoryStore#reading}. */
    public InputStream watch(InputStream content) {
        opened.incrementAndGet();
        open.incrementAndGet();
        return new FilterInputStream(content) {

            private final AtomicBoolean isClosed = new AtomicBoolean();

            @Override
            public void close() throws IOException {
                if (isClosed.compareAndSet(false, true)) {
                    open.decrementAndGet();
                }
                super.close();
            }
        };
    }

    /** All that were opened, also the closed ones. */
    public int opened() {
        return opened.get();
    }

    /** Those that nobody has closed yet. */
    public int open() {
        return open.get();
    }

    /** The content until S3 goes away after so many bytes. The client of the product says it so. */
    public static InputStream brokenAfter(InputStream content, long bytes) {
        return new FilterInputStream(content) {

            private long left = bytes;

            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                return read(one, 0, 1) == -1 ? -1 : Byte.toUnsignedInt(one[0]);
            }

            @Override
            public int read(byte[] target, int offset, int count) throws IOException {
                if (left == 0) {
                    throw new ObjectStoreException(StoreFault.UNREACHABLE);
                }
                int got = super.read(target, offset, (int) Math.min(count, left));
                left -= Math.max(got, 0);
                return got;
            }
        };
    }
}
