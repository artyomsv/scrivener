package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.ops.TestCertificate;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import org.eclipse.microprofile.config.ConfigProvider;

/**
 * One request that is written by hand, because the client of Java cannot stop in the middle of a
 * body.
 */
final class SlowUpload implements AutoCloseable {

    private final SSLSocket socket;
    private final Reader answer;

    /** Sends the headers and the first part of the body. */
    SlowUpload(UploadCall call, String upload, long length, byte[] first) throws IOException {
        String certificate =
                ConfigProvider.getConfig().getValue("docvault.tls.certificate", String.class);
        socket =
                (SSLSocket)
                        TestCertificate.clientFor(Path.of(certificate))
                                .sslContext()
                                .getSocketFactory()
                                .createSocket("localhost", 8443);
        String head =
                String.join(
                        "\r\n",
                        "PUT " + UploadCall.contentOf(upload) + " HTTP/1.1",
                        "Host: localhost:8443",
                        "Cookie: " + call.browser().cookies(),
                        "X-Docvault-Request: 1",
                        "Origin: https://localhost:8443",
                        "Content-Type: application/octet-stream",
                        "Content-Length: " + length,
                        "",
                        "");
        socket.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
        send(first);
        answer =
                new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
    }

    /** The next part of the body. */
    void send(byte[] part) throws IOException {
        socket.getOutputStream().write(part);
        socket.getOutputStream().flush();
    }

    /** Waits until the service waits for the first bytes of so many files. */
    static void waitUntilStarted(int files) throws InterruptedException {
        Instant end = Instant.now().plus(Duration.ofSeconds(20));
        while (started() != files) {
            assertTrue(Instant.now().isBefore(end), () -> started() + " files have started");
            Thread.sleep(20);
        }
    }

    /** No row and no answer shows this moment, so this looks at the threads. */
    private static long started() {
        return Thread.getAllStackTraces().values().stream()
                .filter(calls ->
                        Arrays.stream(calls)
                                .map(StackTraceElement::getClassName)
                                .anyMatch(IncomingFile.class.getName()::equals))
                .count();
    }

    /** The first line of the answer. Empty when the service closed the connection without one. */
    Optional<String> answer(Duration most) throws IOException {
        String line = textTo('\n', most);
        return line.isEmpty() ? Optional.empty() : Optional.of(line);
    }

    /** The whole answer of a refusal, whose body is one JSON object. */
    String refusal() throws IOException {
        return textTo('}', Duration.ofSeconds(20));
    }

    /** Whether the service closes the connection now, and not only after 30 seconds of silence. */
    boolean isClosed() throws IOException {
        try {
            return textTo('\n', Duration.ofSeconds(15)).isEmpty();
        } catch (SocketTimeoutException e) {
            return false;
        } catch (SocketException | SSLException e) {
            // The service has dropped bytes that were on their way.
            return true;
        }
    }

    /** Up to this sign, or up to the end of the connection. */
    private String textTo(char last, Duration most) throws IOException {
        socket.setSoTimeout(Math.toIntExact(most.toMillis()));
        StringBuilder text = new StringBuilder();
        int next = answer.read();
        while (next != -1) {
            text.append((char) next);
            if (next == last) {
                break;
            }
            next = answer.read();
        }
        return text.toString();
    }

    /** The browser goes away. */
    @Override
    public void close() throws IOException {
        socket.close();
    }
}
