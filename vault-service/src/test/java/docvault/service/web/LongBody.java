package docvault.service.web;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLException;

/**
 * A caller that sends its body on and on, also after the answer. The client of Java stops at the
 * answer, so it cannot show what the service does with the rest.
 */
public final class LongBody {

    private static final int PART = 16_384;

    /**
     * What the caller saw.
     *
     * @param answer empty when nothing came
     * @param sent the bytes of the body that left the caller
     * @param open from the last byte of the answer to the end of the connection
     */
    public record Seen(String answer, long sent, Duration open) {}

    private LongBody() {}

    /** Reads up to the end of the connection, so the service must close it. */
    public static Seen send(Socket socket, String head, long size)
            throws IOException, InterruptedException {
        return send(socket, head, size, () -> {});
    }

    /** Tells when the first part of the answer is there. */
    static Seen send(Socket socket, String head, long size, Runnable answered)
            throws IOException, InterruptedException {
        AtomicLong sent = new AtomicLong();
        ByteArrayOutputStream answer = new ByteArrayOutputStream();
        long last = System.nanoTime();
        Duration open;
        Thread body;
        try (socket) {
            socket.getOutputStream().write(head.getBytes(UTF_8));
            body = Thread.ofVirtual().start(() -> sendBody(socket, size, sent));
            byte[] part = new byte[PART];
            try {
                int count = socket.getInputStream().read(part);
                while (count != -1) {
                    if (answer.size() == 0) {
                        answered.run();
                    }
                    answer.write(part, 0, count);
                    last = System.nanoTime();
                    count = socket.getInputStream().read(part);
                }
            } catch (SocketException | SSLException e) {
                // The service cuts a connection with an unread rest. A time limit is a fault.
            }
            open = Duration.ofNanos(System.nanoTime() - last);
        }
        // The end of the connection stops it.
        body.join();
        return new Seen(answer.toString(UTF_8), sent.get(), open);
    }

    private static void sendBody(Socket socket, long size, AtomicLong sent) {
        byte[] part = new byte[PART];
        try {
            OutputStream body = socket.getOutputStream();
            while (sent.get() < size) {
                int next = Math.toIntExact(Math.min(PART, size - sent.get()));
                body.write(part, 0, next);
                sent.addAndGet(next);
            }
        } catch (IOException e) {
            // The answer says what this means.
        }
    }
}
