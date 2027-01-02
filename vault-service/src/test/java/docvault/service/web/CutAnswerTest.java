package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** T-DOC-20: a fault in the middle of an answer, while the client reads nothing. */
@Covers("FR-09")
class CutAnswerTest {

    /** The end of an answer that is sent in parts. */
    private static final String END = "\r\n0\r\n\r\n";

    private static final int PIECE = 64 * 1024;

    private final Vertx vertx = Vertx.vertx();
    private final CompletableFuture<Void> failed = new CompletableFuture<>();

    @AfterEach
    void stopTheServer() throws Exception {
        get(vertx.close());
    }

    @Test
    void aCutAnswerHasNoEnd() throws Exception {
        assertFalse(answerAfter(CutAnswer::ifBegun).endsWith(END));
    }

    /** Why the class is needed. When this is red, Quarkus or Vert.x may cut it without our help. */
    @Test
    void withoutTheCutTheHalfAnswerHasItsEnd() throws Exception {
        assertTrue(answerAfter(context -> {}).endsWith(END));
    }

    private String answerAfter(Consumer<RoutingContext> cut) throws Exception {
        Router router = Router.router(vertx);
        router.get("/TEST").handler(context -> vertx.executeBlocking(() -> fail(context, cut)));
        HttpServer server =
                get(vertx.createHttpServer().requestHandler(router).listen(0, "localhost"));
        // nosemgrep: unencrypted-socket only zeros from a server of this test
        try (Socket client = new Socket()) {
            client.setReceiveBufferSize(PIECE);
            client.setSoTimeout(30_000);
            client.connect(new InetSocketAddress("localhost", server.actualPort()));
            String request = "GET /TEST HTTP/1.1\r\nHost: localhost\r\n\r\n";
            client.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            failed.get(30, TimeUnit.SECONDS);
            byte[] answer = client.getInputStream().readAllBytes();
            return new String(answer, StandardCharsets.ISO_8859_1);
        }
    }

    /** As Quarkus does it after a fault: it gives the answer up, and then it writes the end. */
    private Void fail(RoutingContext context, Consumer<RoutingContext> cut) throws IOException {
        HttpServerResponse response = context.response().setChunked(true);
        try (OutputStream answer = new PacedOutput(new Parts(response))) {
            while (!response.writeQueueFull()) {
                answer.write(new byte[PIECE]);
            }
        }
        cut.accept(context);
        response.reset();
        response.end();
        failed.complete(null);
        return null;
    }

    private static <T> T get(Future<T> future) throws Exception {
        return future.toCompletionStage().toCompletableFuture().get(30, TimeUnit.SECONDS);
    }

    private static final class Parts extends OutputStream {

        private final HttpServerResponse response;

        Parts(HttpServerResponse response) {
            this.response = response;
        }

        @Override
        public void write(int value) {
            write(new byte[] {(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int count) {
            response.write(Buffer.buffer().appendBytes(bytes, offset, count));
        }
    }
}
