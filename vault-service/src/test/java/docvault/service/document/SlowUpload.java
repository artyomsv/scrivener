package docvault.service.document;

import docvault.service.ops.TestCertificate;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import javax.net.ssl.SSLSocket;
import org.eclipse.microprofile.config.ConfigProvider;

/**
 * One request that is written by hand, because the client of Java cannot stop in the middle of a
 * body.
 */
final class SlowUpload implements AutoCloseable {

    private final SSLSocket socket;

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
        socket.getOutputStream().write(first);
        socket.getOutputStream().flush();
    }

    /** The first line of the answer. Empty when the service closed the connection without one. */
    Optional<String> answer(Duration most) throws IOException {
        socket.setSoTimeout(Math.toIntExact(most.toMillis()));
        BufferedReader answer =
                new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        return Optional.ofNullable(answer.readLine());
    }

    /** The browser goes away. */
    @Override
    public void close() throws IOException {
        socket.close();
    }
}
