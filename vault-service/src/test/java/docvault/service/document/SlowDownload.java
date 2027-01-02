package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.account.TestBrowser;
import docvault.service.ops.TestCertificate;
import docvault.service.web.PacedOutput;
import io.quarkus.vertx.utils.VertxOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import javax.net.ssl.SSLSocket;
import org.eclipse.microprofile.config.ConfigProvider;

/** A download by hand, because the client of Java takes an answer as fast as it can. */
public final class SlowDownload implements AutoCloseable {

    private static final Duration LIMIT = Duration.ofSeconds(30);

    /** A writer that waits only for its turn goes on much earlier. */
    private static final Duration STEADY = Duration.ofMillis(300);

    /** With a fixed size, Linux does not make the buffer of a connection larger by itself. */
    private static final int BUFFER = 64 * 1024;

    private final SSLSocket socket;

    /** Sends the request and reads nothing. */
    public SlowDownload(TestBrowser browser, String path) throws IOException {
        this();
        request(browser, path);
    }

    /** Only connects. */
    SlowDownload() throws IOException {
        String certificate =
                ConfigProvider.getConfig().getValue("docvault.tls.certificate", String.class);
        socket =
                (SSLSocket)
                        TestCertificate.clientFor(Path.of(certificate))
                                .sslContext()
                                .getSocketFactory()
                                .createSocket();
        socket.setReceiveBufferSize(BUFFER);
        socket.setSoTimeout(Math.toIntExact(LIMIT.toMillis()));
        socket.connect(new InetSocketAddress("localhost", 8443));
        socket.startHandshake();
    }

    void request(TestBrowser browser, String path) throws IOException {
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

    /** The connection takes no more bytes, because the browser reads nothing. */
    public static void waitUntilTheWriterWaits() throws InterruptedException {
        waitUntilSteady(() -> writersIn(VertxOutputStream.class, "awaitWriteable") > 0);
    }

    /** So many writers wait for the threads of their connections. */
    static void waitUntilTheWritersWaitForTheirTurn(int writers) throws InterruptedException {
        waitUntilSteady(() -> writersIn(PacedOutput.class, "awaitConnection") == writers);
    }

    /** No row and no answer shows this moment, so this looks at the threads. */
    private static void waitUntilSteady(BooleanSupplier waits) throws InterruptedException {
        Instant end = Instant.now().plus(LIMIT);
        Instant since = Instant.now();
        while (since.plus(STEADY).isAfter(Instant.now())) {
            Thread.sleep(20);
            if (!waits.getAsBoolean()) {
                since = Instant.now();
            }
            assertTrue(since.isBefore(end), "the service does not wait for the browser");
        }
    }

    private static long writersIn(Class<?> type, String method) {
        return Thread.getAllStackTraces().values().stream()
                .filter(calls ->
                        Arrays.stream(calls)
                                .anyMatch(call ->
                                        call.getClassName().equals(type.getName())
                                                && call.getMethodName().equals(method)))
                .count();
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

    /** Reads the rest of the connection and keeps nothing. Gives the number of its bytes. */
    public long drained() throws IOException {
        return socket.getInputStream().transferTo(OutputStream.nullOutputStream());
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
