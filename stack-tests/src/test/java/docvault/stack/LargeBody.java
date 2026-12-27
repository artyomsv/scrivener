package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLSocket;

/**
 * One request with a large body, which goes on while the answer is read. The client of Java stops
 * at the first fault of its body, so it could hide an answer that has arrived.
 */
final class LargeBody {

    private static final int PART = 16_384;

    /**
     * What came back, also when the connection broke after it.
     *
     * @param text empty when nothing came
     * @param sent the bytes of the body that left this client
     */
    record Answer(String text, long sent) {

        /** For example "413 file_too_large". Without a code of ours it ends with "-". */
        String summary() {
            if (text.isEmpty()) {
                return "no answer";
            }
            int code = text.indexOf("\"code\":\"");
            return text.substring(9, 12)
                    + " "
                    + (code < 0 ? "-" : text.substring(code + 8, text.indexOf('"', code + 8)));
        }
    }

    private LargeBody() {}

    static Answer send(String path, long size, List<String> headers)
            throws IOException, InterruptedException, GeneralSecurityException {
        String head =
                "POST %s HTTP/1.1\r\nHost: app.localhost:8443\r\nConnection: close\r\n%s\r\nContent-Length: %d\r\n\r\n"
                        .formatted(path, String.join("\r\n", headers), size);
        AtomicLong sent = new AtomicLong();
        Thread body;
        String text;
        try (SSLSocket socket =
                (SSLSocket)
                        Stack.context().getSocketFactory().createSocket("app.localhost", 8443)) {
            socket.setSoTimeout(Math.toIntExact(Stack.LIMIT.toMillis()));
            socket.getOutputStream().write(head.getBytes(US_ASCII));
            body = Thread.ofVirtual().start(() -> sendBody(socket, size, sent));
            text = read(socket.getInputStream());
        }
        // The end of the connection stops it.
        body.join();
        return new Answer(text, sent.get());
    }

    /** The other side may end the connection before the end of the body. */
    private static void sendBody(SSLSocket socket, long size, AtomicLong sent) {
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

    private static String read(InputStream answer) {
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        byte[] part = new byte[PART];
        try {
            int count = answer.read(part);
            while (count != -1) {
                text.write(part, 0, count);
                count = answer.read(part);
            }
        } catch (IOException e) {
            // What came before the break counts.
        }
        return text.toString(US_ASCII);
    }
}
