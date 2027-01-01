package docvault.service.job;

import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerRequest;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * The body of a request as a stream that one virtual thread reads. It asks the network for the next
 * part only when the last one is used up, so a slow reader stops the sender and no body is held as
 * a whole. It counts the bytes and refuses at the first one over the limit.
 */
final class BodyStream extends InputStream {

    /** The connection of a sender that is silent for longer is closed. */
    static final Duration MAX_SILENCE = Duration.ofSeconds(30);

    /** An unread rest up to this size is dropped. For a larger one the connection is closed. */
    private static final long SMALL_REST = 64 * 1024;

    private enum Kind {
        DATA,
        END,
        BROKEN
    }

    /** What the network gave. Only DATA has bytes. */
    private record Part(Kind kind, Buffer bytes) {}

    private static final Buffer NOTHING = Buffer.buffer();

    private final HttpServerRequest request;
    private final long limit;
    private final Duration maxSilence;
    private final long announced;

    /** Holds max one part and the end, because each part is asked for. */
    private final BlockingQueue<Part> parts = new LinkedBlockingQueue<>();

    private Buffer part = NOTHING;
    private int place;
    private long total;
    private boolean ended;
    private boolean broken;

    /** Only in the first handler of the request, before a part of the body can come. */
    BodyStream(HttpServerRequest request, long limit, Duration maxSilence) {
        this.request = request;
        this.limit = limit;
        this.maxSilence = maxSilence;
        this.announced = announced(request);
        request.pause();
        request.handler(bytes -> parts.add(new Part(Kind.DATA, bytes)));
        request.endHandler(end -> parts.add(new Part(Kind.END, NOTHING)));
        request.exceptionHandler(fault -> parts.add(new Part(Kind.BROKEN, NOTHING)));
    }

    /** Vert.x refuses a length that is no number before this. */
    private static long announced(HttpServerRequest request) {
        if (request.getHeader(HttpHeaders.TRANSFER_ENCODING) != null) {
            return Long.MAX_VALUE;
        }
        String length = request.getHeader(HttpHeaders.CONTENT_LENGTH);
        return length == null ? 0 : Long.parseLong(length);
    }

    /** Refuses an announced length over the limit before a byte is read. */
    void checkLength() {
        if (announced != Long.MAX_VALUE && announced > limit) {
            throw new Refusal(ErrorCode.FILE_TOO_LARGE);
        }
    }

    @Override
    public int read() {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
    }

    @Override
    public int read(byte[] target, int offset, int count) {
        Objects.checkFromIndexSize(offset, count, target.length);
        if (count == 0) {
            return 0;
        }
        while (!ended && place == part.length()) {
            next();
        }
        if (ended) {
            return -1;
        }
        int got = Math.min(count, part.length() - place);
        part.getBytes(place, place + got, target, offset);
        place += got;
        return got;
    }

    private void next() {
        if (broken) {
            throw new Refusal(ErrorCode.MALFORMED_REQUEST);
        }
        request.fetch(1);
        Part got = take();
        switch (got.kind()) {
            case DATA -> use(got.bytes());
            case END -> ended = true;
            case BROKEN -> {
                broken = true;
                throw new Refusal(ErrorCode.MALFORMED_REQUEST);
            }
        }
    }

    private void use(Buffer bytes) {
        total += bytes.length();
        if (total > limit) {
            throw new Refusal(ErrorCode.FILE_TOO_LARGE);
        }
        part = bytes;
        place = 0;
    }

    /** A long silence counts as a broken body. The thread is interrupted when the service stops. */
    private Part take() {
        try {
            Part got = parts.poll(maxSilence.toMillis(), TimeUnit.MILLISECONDS);
            return got == null ? new Part(Kind.BROKEN, NOTHING) : got;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Refusal(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    /** True when {@link #dropRest} cannot drop what nobody has read yet. */
    boolean leavesARest() {
        return !ended && (broken || announced > SMALL_REST);
    }

    /**
     * Drops a small rest, so the connection can carry the next request. False when it cannot: then
     * the caller closes it.
     */
    boolean dropRest() {
        if (ended) {
            return true;
        }
        if (leavesARest()) {
            return false;
        }
        request.handler(null);
        request.resume();
        return true;
    }
}
