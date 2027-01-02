package docvault.stack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;

/**
 * A download by hand, because the client of Java takes an answer as fast as it can. Here nobody
 * takes a byte that the caller did not read.
 */
final class OpenDownload implements AutoCloseable {

    /** With a fixed size, Linux does not make the buffer of a connection larger by itself. */
    private static final int BUFFER = 64 * 1024;

    private static final Pattern LENGTH = Pattern.compile("\r\ncontent-length: (\\d+)\r\n");

    private static final Pattern FILE_NAME = Pattern.compile("; filename=\"([^\"/]+)\"\r\n");

    private final SSLSocket socket;

    private final String head;

    /**
     * Reads the answer up to its first byte.
     *
     * @param address where web listens. Its certificate must still have the name of the app
     */
    OpenDownload(String address, String path, String cookies)
            throws IOException, GeneralSecurityException {
        URI app = URI.create(Stack.APP);
        socket = connect(address);
        String request =
                String.join(
                        "\r\n",
                        "GET " + path + " HTTP/1.1",
                        "Host: " + app.getAuthority(),
                        "Cookie: " + cookies,
                        "Connection: close",
                        "",
                        "");
        socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
        head = head(socket.getInputStream());
        assertTrue(head.startsWith("http/1.1 200 "), head.lines().findFirst().orElse(""));
    }

    /** A connection to web, which must show the name of the app. */
    static SSLSocket connect(String address) throws IOException, GeneralSecurityException {
        URI app = URI.create(Stack.APP);
        // nosemgrep: unencrypted-socket it changes to TLS before it sends data
        Socket line = new Socket();
        line.setReceiveBufferSize(BUFFER);
        line.setSoTimeout(Math.toIntExact(Stack.LIMIT.toMillis()));
        line.connect(new InetSocketAddress(address, app.getPort()));
        SSLSocket socket =
                (SSLSocket)
                        Stack.context()
                                .getSocketFactory()
                                .createSocket(line, app.getHost(), app.getPort(), true);
        SSLParameters rules = socket.getSSLParameters();
        rules.setEndpointIdentificationAlgorithm("HTTPS");
        socket.setSSLParameters(rules);
        return socket;
    }

    /** In small letters. */
    static String head(InputStream answer) throws IOException {
        StringBuilder head = new StringBuilder();
        while (head.indexOf("\r\n\r\n") < 0) {
            int next = answer.read();
            assertTrue(next != -1, "the answer ends in its headers");
            head.append((char) next);
        }
        return head.toString().toLowerCase(Locale.ROOT);
    }

    /** The bytes that the answer promises. A client that gets fewer knows that it is not whole. */
    long length() {
        assertFalse(head.contains("transfer-encoding"), "the answer has a length");
        return Long.parseLong(found(LENGTH));
    }

    /** The name that a browser gives to the file, in small letters. */
    String fileName() {
        return found(FILE_NAME);
    }

    private String found(Pattern pattern) {
        Matcher found = pattern.matcher(head);
        assertTrue(found.find(), () -> "the answer does not have " + pattern);
        return found.group(1);
    }

    /** All that comes after the headers. Only for an answer with a length. */
    InputStream content() throws IOException {
        return socket.getInputStream();
    }

    /** The content of an answer whose length nobody knows before its end. */
    InputStream contentInChunks() throws IOException {
        assertTrue(head.contains("\r\ntransfer-encoding: chunked\r\n"), "the answer has chunks");
        return new Chunks(socket.getInputStream());
    }

    /** Equal to these bytes, and nothing after them. */
    static boolean isWhole(InputStream expected, InputStream content) throws IOException {
        byte[] part = new byte[64 * 1024];
        for (int got = content.read(part); got != -1; got = content.read(part)) {
            byte[] wanted = expected.readNBytes(got);
            assertEquals(
                    -1,
                    Arrays.mismatch(wanted, Arrays.copyOf(part, got)),
                    "the first other byte of a part");
        }
        return expected.read() == -1;
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
