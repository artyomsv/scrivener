import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

/**
 * Stands for a server that a client of the stack calls (ci/tls-cases.sh). Each port has its own
 * certificate. It writes one line for each TLS connection: "accepted" when the client sent data,
 * and "refused" when the client gave up before. A client with a check of the name after the
 * handshake is also "refused", because it sends nothing. It speaks TLS at once or, for a client of
 * PostgreSQL, after the short question of that protocol.
 *
 * <pre>TlsStandIn word-of-the-key-files port=key-file...</pre>
 */
public final class TlsStandIn {

    private static final int LIMIT_MILLIS = 20_000;

    /** The codes of the protocol of PostgreSQL. */
    private static final int WANTS_TLS = 80877103;

    private static final int WANTS_KERBEROS = 80877104;

    private TlsStandIn() {}

    public static void main(String[] args) throws IOException, GeneralSecurityException {
        for (String door : Arrays.copyOfRange(args, 1, args.length)) {
            String[] parts = door.split("=", 2);
            SSLContext context = context(Path.of(parts[1]), args[0]);
            // nosemgrep: unencrypted-socket each connection changes to TLS before it reads data
            ServerSocket server = new ServerSocket(Integer.parseInt(parts[0]));
            Thread.ofPlatform().start(() -> listen(server, context));
        }
        System.out.println("ready");
    }

    private static SSLContext context(Path file, String word)
            throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(file)) {
            store.load(in, word.toCharArray());
        }
        KeyManagerFactory keys =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, word.toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys.getKeyManagers(), null, null);
        return context;
    }

    private static void listen(ServerSocket server, SSLContext context) {
        while (true) {
            try {
                Socket socket = server.accept();
                Thread.ofVirtual().start(() -> judge(socket, context));
            } catch (IOException e) {
                System.out.println("a connection broke: " + e);
            }
        }
    }

    private static void judge(Socket socket, SSLContext context) {
        int port = socket.getLocalPort();
        try (socket) {
            socket.setSoTimeout(LIMIT_MILLIS);
            int first = socket.getInputStream().read();
            if (first < 0) {
                return;
            }
            InputStream before = null;
            if (first == 0) {
                startOfPostgres(socket);
            } else {
                before = new ByteArrayInputStream(new byte[] {(byte) first});
            }
            System.out.println(
                    port + " " + (sendsData(socket, before, context) ? "accepted" : "refused"));
        } catch (IOException e) {
            System.out.println(port + " broken: " + e);
        }
    }

    /** The first byte is read already. All numbers here have four bytes. */
    private static void startOfPostgres(Socket socket) throws IOException {
        DataInputStream in = new DataInputStream(socket.getInputStream());
        in.skipNBytes(3);
        int code = in.readInt();
        while (code == WANTS_KERBEROS) {
            socket.getOutputStream().write('N');
            in.skipNBytes(4);
            code = in.readInt();
        }
        if (code != WANTS_TLS) {
            throw new IOException("a client of PostgreSQL without TLS");
        }
        socket.getOutputStream().write('S');
    }

    private static boolean sendsData(Socket socket, InputStream before, SSLContext context)
            throws IOException {
        // nosemgrep: unencrypted-socket this is the TLS socket
        Socket secured = context.getSocketFactory().createSocket(socket, before, true);
        try (SSLSocket tls = (SSLSocket) secured) {
            return tls.getInputStream().read() >= 0;
        } catch (SocketTimeoutException e) {
            // A client that waits did not refuse.
            throw e;
        } catch (IOException e) {
            return false;
        }
    }
}
