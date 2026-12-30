package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.account.TestBrowser;
import docvault.service.ops.TestCertificate;
import io.quarkus.vertx.utils.VertxOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import javax.net.ssl.SSLSocket;
import org.eclipse.microprofile.config.ConfigProvider;

/** A download by hand, because the client of Java takes an answer as fast as it can. */
final class SlowDownload implements AutoCloseable {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    private final SSLSocket socket;

    /** Sends the request and reads nothing. */
    SlowDownload(TestBrowser browser, String path) throws IOException {
        String certificate =
                ConfigProvider.getConfig().getValue("docvault.tls.certificate", String.class);
        socket =
                (SSLSocket)
                        TestCertificate.clientFor(Path.of(certificate))
                                .sslContext()
                                .getSocketFactory()
                                .createSocket("localhost", 8443);
        socket.setSoTimeout(Math.toIntExact(LIMIT.toMillis()));
        String head =
                String.join(
                        "\r\n",
                        "GET " + path + " HTTP/1.1",
                        "Host: localhost:8443",
                        "Cookie: " + browser.cookies(),
                        "Connection: close",
                        "",
                        "");
        socket.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }

    /** No row and no answer shows this moment, so this looks at the threads. */
    static void waitUntilTheWriterWaits() throws InterruptedException {
        Instant end = Instant.now().plus(LIMIT);
        while (!isWaiting()) {
            assertTrue(Instant.now().isBefore(end), "the service does not wait for the browser");
            Thread.sleep(20);
        }
    }

    private static boolean isWaiting() {
        return Thread.getAllStackTraces().values().stream()
                .anyMatch(calls ->
                        Arrays.stream(calls)
                                .anyMatch(call ->
                                        call.getClassName()
                                                        .equals(VertxOutputStream.class.getName())
                                                && call.getMethodName().equals("awaitWriteable")));
    }

    /** All that comes after the headers. */
    byte[] body() throws IOException {
        InputStream answer = socket.getInputStream();
        StringBuilder head = new StringBuilder();
        while (head.indexOf("\r\n\r\n") < 0) {
            int next = answer.read();
            assertTrue(next != -1, "the answer ends in its headers");
            head.append((char) next);
        }
        assertTrue(head.toString().startsWith("HTTP/1.1 200 "), head::toString);
        return answer.readAllBytes();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
