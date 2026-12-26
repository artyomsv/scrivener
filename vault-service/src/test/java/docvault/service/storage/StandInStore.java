package docvault.service.storage;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import docvault.service.ops.TestCertificate;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * Stands for an S3 server that gives a planned answer to each request. A real one gives such faults
 * only by chance.
 */
final class StandInStore implements AutoCloseable {

    /** The text of the server. It may not come out of the client. */
    static final String HIDDEN = "CANARY-answer";

    static final StorageKey KEY = new StorageKey("TEST-key", "CANARY-secret");

    /** One that arrived with its whole body. The names of the headers have lower case. */
    record Request(String method, String path, Map<String, String> headers, int bytes) {}

    @FunctionalInterface
    interface Answer {
        void give(HttpExchange exchange) throws IOException;
    }

    private final TestCertificate certificate = new TestCertificate();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final Path ca;
    private final HttpsServer server;

    StandInStore(Answer answer) throws IOException, GeneralSecurityException {
        Map<String, String> files = certificate.start();
        ca = Path.of(files.get("docvault.tls.certificate"));
        // Each address of this machine, because the client refuses the loopback one.
        server = HttpsServer.create(new InetSocketAddress(0), 0);
        server.setHttpsConfigurator(
                new HttpsConfigurator(tls(ca, Path.of(files.get("docvault.tls.key")))));
        server.createContext(
                "/",
                exchange -> {
                    try (exchange) {
                        requests.add(read(exchange));
                        answer.give(exchange);
                    }
                });
        server.start();
    }

    private static Request read(HttpExchange exchange) throws IOException {
        Map<String, String> headers = new TreeMap<>();
        exchange.getRequestHeaders()
                .forEach((name, values) ->
                        headers.put(name.toLowerCase(Locale.ROOT), String.join(",", values)));
        int bytes = exchange.getRequestBody().readAllBytes().length;
        return new Request(
                exchange.getRequestMethod(), exchange.getRequestURI().getPath(), headers, bytes);
    }

    static Answer text(int status, String body) {
        return exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/xml");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        };
    }

    static Answer refusal(int status, String code) {
        return text(
                status,
                "<Error><Code>%1$s</Code><Message>%2$s</Message><RequestId>%2$s</RequestId></Error>"
                        .formatted(code, HIDDEN));
    }

    List<Request> requests() {
        return List.copyOf(requests);
    }

    String address() {
        return "https://localhost:" + server.getAddress().getPort();
    }

    S3ObjectStore open() {
        return TestObjectStore.opened(S3ObjectStore.open(settings(ca), HostOfThisMachine.LOOKUP));
    }

    S3DeleteList openList() {
        return TestObjectStore.opened(S3DeleteList.open(settings(ca), HostOfThisMachine.LOOKUP));
    }

    StorageSettings settings(Path trusted) {
        return new StorageSettings(
                address(), "us-east-1", TestObjectStore.VAULT, Optional.of(trusted), KEY);
    }

    @Override
    public void close() {
        server.stop(0);
        certificate.stop();
    }

    private static SSLContext tls(Path certificate, Path key)
            throws IOException, GeneralSecurityException {
        Certificate chain;
        try (InputStream file = Files.newInputStream(certificate)) {
            chain = CertificateFactory.getInstance("X.509").generateCertificate(file);
        }
        String text = Files.readString(key).replaceAll("-----[A-Z ]+-----", "");
        PrivateKey secret =
                KeyFactory.getInstance("EC")
                        .generatePrivate(
                                new PKCS8EncodedKeySpec(Base64.getMimeDecoder().decode(text)));
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        store.setKeyEntry("test", secret, new char[0], new Certificate[] {chain});
        KeyManagerFactory keys =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, new char[0]);
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(keys.getKeyManagers(), null, null);
        return context;
    }

    /** A private address of this machine. */
    static final class HostOfThisMachine {

        static final HostLookup LOOKUP = host -> new InetAddress[] {address()};

        private HostOfThisMachine() {}

        private static InetAddress address() {
            try {
                return NetworkInterface.networkInterfaces()
                        .flatMap(NetworkInterface::inetAddresses)
                        .filter(Inet4Address.class::isInstance)
                        .filter(InetAddress::isSiteLocalAddress)
                        .findFirst()
                        .orElseThrow();
            } catch (IOException e) {
                throw new IllegalStateException("No network interface", e);
            }
        }
    }
}
