package docvault.gateway;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLContext;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/test/java/dev/codespire/modelproxy/RawSockets.java, FSL-1.1-ALv2.
/** Requests as raw text over TLS, because an HTTP client refuses to send a wrong one. */
final class RawCall implements AutoCloseable {

    private static final int LIMIT_MILLIS = 10_000;

    private final Socket socket;

    private RawCall(Socket socket) {
        this.socket = socket;
    }

    static RawCall open(SSLContext tls, InetSocketAddress address) throws IOException {
        Socket socket = tls.getSocketFactory().createSocket();
        socket.setSoTimeout(LIMIT_MILLIS);
        socket.connect(address, LIMIT_MILLIS);
        return new RawCall(socket);
    }

    RawCall write(String text) throws IOException {
        socket.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
        socket.getOutputStream().flush();
        return this;
    }

    /** All bytes until the server closes the connection. Empty if it does so without an answer. */
    String answer() throws IOException {
        StringBuilder answer = new StringBuilder();
        try {
            for (int next = read(); next != -1; next = read()) {
                answer.append((char) next);
            }
        } catch (SocketTimeoutException e) {
            throw new AssertionError("The connection is still open after: " + answer, e);
        } catch (IOException e) {
            // The server closed the connection in a hard way. What came before counts.
        }
        return answer.toString();
    }

    /** For an answer after which the server still waits for the rest of the request. */
    String answerUntil(String end) throws IOException {
        StringBuilder answer = new StringBuilder();
        while (!answer.toString().endsWith(end)) {
            int next = read();
            if (next == -1) {
                throw new AssertionError("The answer is too short: " + answer);
            }
            answer.append((char) next);
        }
        return answer.toString();
    }

    OutputStream output() throws IOException {
        return socket.getOutputStream();
    }

    InputStream input() throws IOException {
        return socket.getInputStream();
    }

    /** Whether the server closes the connection in this time and sends nothing. */
    boolean closesWithin(int millis) throws IOException {
        socket.setSoTimeout(millis);
        try {
            return read() == -1;
        } catch (SocketTimeoutException e) {
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    private int read() throws IOException {
        return socket.getInputStream().read();
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
