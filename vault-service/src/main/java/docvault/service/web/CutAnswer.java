package docvault.service.web;

import io.vertx.core.http.HttpVersion;
import io.vertx.core.net.impl.ConnectionBase;
import io.vertx.ext.web.RoutingContext;
import java.time.Duration;

/**
 * Cuts an answer without a length after a fault, so that the client sees a broken one
 * (docs/spec/05, section 18.3).
 *
 * <p>Quarkus closes the connection too, but only behind the bytes that still wait for the client.
 * Then it writes the end of the answer. While the client is slow, this end arrives before the
 * connection closes, and the half answer looks like a whole one.
 */
public final class CutAnswer {

    /** The thread of the connection closes it at once. So this is only for a thread that hangs. */
    private static final Duration LIMIT = Duration.ofSeconds(10);

    private CutAnswer() {}

    /**
     * Does nothing before the first byte, because a normal error answer is possible then. HTTP/2
     * has an own sign for a broken answer, and its connection has other answers too.
     *
     * <p>Call it on the thread of the request and throw the fault after it.
     */
    public static void ifBegun(RoutingContext context) {
        if (context.response().headWritten() && context.request().version() != HttpVersion.HTTP_2) {
            ConnectionBase connection = (ConnectionBase) context.request().connection();
            // A normal close begins at Vert.x, which waits for the client first. The first place of
            // the pipeline is behind Vert.x and TLS, so the bytes that wait are thrown away.
            connection
                    .channel()
                    .pipeline()
                    .firstContext()
                    .close()
                    .awaitUninterruptibly(LIMIT.toMillis());
        }
    }
}
