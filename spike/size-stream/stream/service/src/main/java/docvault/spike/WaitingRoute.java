package docvault.spike;

import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.HttpURLConnection;

/** The same download, but the thread waits until each part is written before it reads the next one. */
@ApplicationScoped
public class WaitingRoute {
    void add(@Observes Router router) {
        router.get("/api/uploads/:uploadId/content-waiting").blockingHandler(WaitingRoute::send, false);
    }

    private static void send(RoutingContext context) {
        try {
            HttpURLConnection store = ContentResource.store(context.pathParam("uploadId"));
            try (InputStream content = store.getInputStream()) {
                context.response().putHeader("Content-Length", Long.toString(store.getContentLengthLong()));
                for (byte[] part = content.readNBytes(1 << 16); part.length > 0; part = content.readNBytes(1 << 16)) {
                    context.response().write(Buffer.buffer(part)).toCompletionStage().toCompletableFuture().join();
                }
            }
            context.response().end();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
