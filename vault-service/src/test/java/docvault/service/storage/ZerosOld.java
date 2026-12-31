package docvault.service.storage;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/** A content that costs no time. It counts what the client took. */
final class ZerosOld extends InputStream {

    private final long size;
    private final AtomicLong given = new AtomicLong();

    ZerosOld(long size) {
        this.size = size;
    }

    @Override
    public int read() {
        return read(new byte[1], 0, 1) == -1 ? -1 : 0;
    }

    @Override
    public int read(byte[] target, int offset, int count) {
        int got = (int) Math.min(count, size - given.get());
        if (got == 0) {
            return -1;
        }
        Arrays.fill(target, offset, offset + got, (byte) 0);
        given.addAndGet(got);
        return got;
    }

    /** From then on the client waits for the storage. */
    void awaitSilence() throws InterruptedException {
        long before = -1;
        while (given.get() == 0 || given.get() != before) {
            before = given.get();
            Thread.sleep(500);
        }
    }

    long given() {
        return given.get();
    }

    /** Waits before its first byte and once more in the middle. */
    static final class Slow extends FilterInputStream {

        private final Duration pause;
        private final long middle;
        private long given;
        private int pauses;

        Slow(long size, Duration pause) {
            super(new ZerosOld(size));
            this.pause = pause;
            this.middle = size / 2;
        }

        @Override
        public int read(byte[] target, int offset, int count) throws IOException {
            if (given >= pauses * middle && pauses < 2) {
                pauses++;
                sleep();
            }
            int got = super.read(target, offset, count);
            given += Math.max(got, 0);
            return got;
        }

        private void sleep() {
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
