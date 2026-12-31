package docvault.service.storage;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/** A content that costs no time. It counts what the client took. */
final class Zeros extends InputStream {

    private final long size;
    private final AtomicLong given = new AtomicLong();

    Zeros(long size) {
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

    /** What a person does while a file is on its way. */
    interface Pause {
        void take() throws InterruptedException;
    }

    /** Waits once, before the byte at this place. */
    static final class Waiting extends FilterInputStream {

        private final long place;
        private final Pause pause;
        private long given;
        private boolean hasWaited;

        Waiting(long size, long place, Pause pause) {
            super(new Zeros(size));
            this.place = place;
            this.pause = pause;
        }

        @Override
        public int read(byte[] target, int offset, int count) throws IOException {
            if (given >= place && !hasWaited) {
                hasWaited = true;
                sleep();
            }
            int got = super.read(target, offset, count);
            given += Math.max(got, 0);
            return got;
        }

        private void sleep() {
            try {
                pause.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
