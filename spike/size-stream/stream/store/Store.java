import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/** Stands for S3. Holds each body in memory. A path that starts with "slow" is read with about 12 MB/s. */
public final class Store {
    private static final Map<String, byte[]> CONTENT = new ConcurrentHashMap<>();

    private Store() {}

    public static void main(String[] args) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", Store::answer);
        server.start();
    }

    private static void answer(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        try (exchange) {
            if (exchange.getRequestMethod().equals("PUT")) {
                int length = Integer.parseInt(exchange.getRequestHeaders().getFirst("Content-Length"));
                CONTENT.put(path, read(exchange.getRequestBody(), length, path.startsWith("/slow")));
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            byte[] content = CONTENT.get(path);
            if (content == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.sendResponseHeaders(200, content.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(content);
            }
        }
    }

    private static byte[] read(InputStream in, int length, boolean slow) throws IOException {
        byte[] content = new byte[length];
        int size = 0;
        while (size < length) {
            int read = in.read(content, size, Math.min(1 << 16, length - size));
            if (read < 0) {
                throw new IOException("body too short");
            }
            size += read;
            if (slow) {
                try {
                    Thread.sleep(Math.max(1, read / 12_000));
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
            }
        }
        return content;
    }
}
