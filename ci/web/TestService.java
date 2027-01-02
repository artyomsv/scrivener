import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * Stands for vault-service behind the image "web" (ci/test-web-proxy.sh). It keeps no body. Each
 * path without an own meaning gives the request back, so the test sees what "web" forwards.
 *
 * <pre>TestService word-of-the-key-files file-with-own-headers port=key-file...</pre>
 */
public final class TestService {

    private static final int BODY_BYTES = 50_000_000;
    private static final int LINE_BYTES = 4096;
    private static final String REQUEST_ID = "00000000-0000-4000-8000-000000000000";

    private final List<String> ownHeaders;

    /** The browser of the last part of an export went away before the end. */
    private volatile boolean isBrowserGone;

    private TestService(List<String> ownHeaders) {
        this.ownHeaders = ownHeaders;
    }

    public static void main(String[] args) throws IOException, GeneralSecurityException {
        TestService service = new TestService(Files.readAllLines(Path.of(args[1])));
        for (String port : Arrays.copyOfRange(args, 2, args.length)) {
            String[] parts = port.split("=", 2);
            service.listen(Integer.parseInt(parts[0]), context(Path.of(parts[1]), args[0]));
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
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(keys.getKeyManagers(), null, null);
        return context;
    }

    private void listen(int port, SSLContext context) throws IOException {
        HttpsServer server = HttpsServer.create(new InetSocketAddress(port), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(context));
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::answer);
        server.createContext("/api/exports/", this::sendPart);
        server.start();
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            exchange.getResponseHeaders().set("X-Request-Id", REQUEST_ID);
            String target = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
            switch (target) {
                case "PUT /api/uploads/TEST/content" -> send(exchange, 200, digestOfBody(exchange));
                case "PUT /api/vault/checks/TEST/unlock-key" -> {
                    String digest = digestOfBody(exchange);
                    // A file that web makes for this body stays open until the answer.
                    pause(3000);
                    send(exchange, 200, digest);
                }
                case "GET /api/uploads/TEST/content" -> sendBody(exchange);
                case "GET /api/TEST-missing" -> exchange.sendResponseHeaders(404, -1);
                case "GET /api/TEST-gone" -> send(exchange, 200, "gone: " + isBrowserGone);
                case "GET /api/TEST-own-headers" -> {
                    addOwnHeaders(exchange);
                    send(exchange, 200, target);
                }
                default -> send(exchange, 200, requestOf(exchange));
            }
        }
    }

    /**
     * A part of an export has no length. This one never has its end: TEST-cut breaks after its
     * first bytes, and each other one goes on until nobody takes it.
     */
    private void sendPart(HttpExchange exchange) throws IOException {
        isBrowserGone = false;
        exchange.sendResponseHeaders(200, 0);
        OutputStream out = exchange.getResponseBody();
        boolean isCut = exchange.getRequestURI().getPath().contains("/TEST-cut/");
        try {
            do {
                out.write("CANARY-part\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                pause(20);
            } while (!isCut);
        } catch (IOException e) {
            isBrowserGone = true;
        }
        // To close the exchange would write a good end. After a fault the server cuts.
        throw new IOException("the part has no end");
    }

    private void addOwnHeaders(HttpExchange exchange) {
        for (String header : ownHeaders) {
            String[] parts = header.split(": ", 2);
            exchange.getResponseHeaders().set(parts[0], parts[1]);
        }
    }

    /** The target as it came, then one line per header. */
    private static String requestOf(HttpExchange exchange) {
        return exchange.getRequestURI()
                + "\n"
                + exchange.getRequestHeaders().entrySet().stream()
                        .flatMap(header ->
                                header.getValue().stream()
                                        .map(value -> header.getKey() + ": " + value))
                        .collect(Collectors.joining("\n", "", "\n"));
    }

    private static void send(HttpExchange exchange, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void pause(int milliseconds) throws IOException {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    /** The number of bytes and their SHA-256. */
    private static String digestOfBody(HttpExchange exchange) throws IOException {
        try (InputStream in = exchange.getRequestBody()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            long count = 0;
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
                count += read;
            }
            return count + " " + HexFormat.of().formatHex(digest.digest());
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /** Each 4 KB start with the marker. */
    private static void sendBody(HttpExchange exchange) throws IOException {
        exchange.sendResponseHeaders(200, BODY_BYTES);
        try (OutputStream out = exchange.getResponseBody()) {
            for (int sent = 0; sent < BODY_BYTES; sent += LINE_BYTES) {
                String start = "CANARY-body " + sent + " ";
                String line = start + ".".repeat(LINE_BYTES - start.length() - 1) + "\n";
                byte[] bytes = line.getBytes(StandardCharsets.US_ASCII);
                out.write(bytes, 0, Math.min(LINE_BYTES, BODY_BYTES - sent));
            }
        }
    }
}
