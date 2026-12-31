package docvault.service.storage;

import docvault.service.ops.TestCertificate;
import docvault.service.storage.StandInStore.HostOfThisMachine;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stands for a storage that keeps the connection open and says nothing more. A real one does this
 * when its disk or its computer hangs. Its sockets take little, so the client must wait soon.
 */
final class SilentStore implements AutoCloseable {

    /** What it does with each request that comes from now on. */
    enum Way {
        GOOD,
        /** It reads the head of an upload, and then no byte of the body. */
        TAKES_NOTHING,
        /** 1 MiB, then a pause, and so on. */
        TAKES_SLOWLY,
        /** It gives the start of a file and then no more. */
        STOPS_TO_GIVE
    }

    /** Of each download. */
    static final int FILE = 8 << 20;

    /** What comes of a file before it stops. */
    static final int START = 100_000;

    static final Duration PAUSE = Duration.ofMillis(400);

    private static final int BUFFER = 16 * 1024;

    private static final int STEP = 1 << 20;

    private static final Pattern LENGTH = Pattern.compile("\r\ncontent-length: ([0-9]+)\r\n");

    private static final byte[] PART = new byte[64 * 1024];

    private final TestCertificate certificate = new TestCertificate();
    private final CountDownLatch end = new CountDownLatch(1);
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final List<S3ObjectStore> stores = new CopyOnWriteArrayList<>();
    private final StorageSettings settings;
    private final ServerSocket server;

    private volatile Way way;

    SilentStore(Way way) throws IOException, GeneralSecurityException {
        this.way = way;
        Map<String, String> files = certificate.start();
        Path ca = Path.of(files.get("docvault.tls.certificate"));
        server =
                StandInStore.tls(ca, Path.of(files.get("docvault.tls.key")))
                        .getServerSocketFactory()
                        .createServerSocket();
        // Before the port opens, so each connection has it.
        server.setReceiveBufferSize(BUFFER);
        server.bind(new InetSocketAddress(0), 200);
        settings =
                new StorageSettings(
                        "https://localhost:" + server.getLocalPort(),
                        "us-east-1",
                        TestObjectStore.VAULT,
                        Optional.of(ca),
                        StandInStore.KEY);
        Thread.ofVirtual().start(this::accept);
    }

    void go(Way next) {
        way = next;
    }

    /** It ends with this server. */
    S3ObjectStore open(Duration writeLimit) {
        S3ObjectStore store =
                TestObjectStore.opened(
                        S3ObjectStore.open(settings, HostOfThisMachine.LOOKUP, writeLimit));
        stores.add(store);
        return store;
    }

    private void accept() {
        try {
            while (true) {
                Socket socket = server.accept();
                sockets.add(socket);
                Thread.ofVirtual().start(() -> serve(socket));
            }
        } catch (IOException e) {
            // The test is over.
        }
    }

    private void serve(Socket socket) {
        try (socket) {
            InputStream requests = socket.getInputStream();
            for (String head = head(requests); !head.isEmpty(); head = head(requests)) {
                if (head.startsWith("get ")) {
                    give(socket.getOutputStream());
                } else {
                    take(head, requests, socket.getOutputStream());
                }
            }
        } catch (IOException e) {
            // The client has ended the connection.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** With small letters, or empty at the end of the connection. */
    private static String head(InputStream requests) throws IOException {
        StringBuilder head = new StringBuilder();
        while (head.indexOf("\r\n\r\n") < 0) {
            int next = requests.read();
            if (next == -1) {
                return "";
            }
            head.append((char) next);
        }
        return head.toString().toLowerCase(Locale.ROOT);
    }

    private void take(String head, InputStream body, OutputStream answer)
            throws IOException, InterruptedException {
        if (head.contains("\r\nexpect: 100-continue\r\n")) {
            send(answer, "HTTP/1.1 100 Continue\r\n\r\n");
        }
        Way now = way;
        if (now == Way.TAKES_NOTHING) {
            end.await();
            return;
        }
        Matcher length = LENGTH.matcher(head);
        if (!length.find()) {
            throw new IOException("An upload without its length");
        }
        long left = Long.parseLong(length.group(1));
        while (left > 0) {
            long step = Math.min(left, STEP);
            body.skipNBytes(step);
            left -= step;
            if (now == Way.TAKES_SLOWLY) {
                Thread.sleep(PAUSE);
            }
        }
        send(answer, "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n");
    }

    private void give(OutputStream answer) throws IOException, InterruptedException {
        send(answer, "HTTP/1.1 200 OK\r\nContent-Length: " + FILE + "\r\n\r\n");
        if (way == Way.STOPS_TO_GIVE) {
            answer.write(new byte[START]);
            end.await();
            return;
        }
        for (int given = 0; given < FILE; given += PART.length) {
            answer.write(PART);
        }
    }

    private static void send(OutputStream answer, String text) throws IOException {
        answer.write(text.getBytes(StandardCharsets.US_ASCII));
    }

    /** The connections first, so the end of a client never waits for the write of a red test. */
    @Override
    public void close() throws IOException {
        server.close();
        end.countDown();
        for (Socket socket : sockets) {
            socket.close();
        }
        stores.forEach(S3ObjectStore::close);
        certificate.stop();
    }
}
