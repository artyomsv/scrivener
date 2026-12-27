package docvault.service.web;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.impl.ConnectionBase;
import io.vertx.ext.web.RoutingContext;
import java.time.Duration;

/**
 * Ends the connection of an HTTP/1 request with a body that nobody reads to its end (docs/spec/01,
 * section 13). A connection that is closed with unread bytes is cut, and then the answer can be
 * lost on its way. So the service stops to read, and the other side gets time to read the answer.
 */
public final class LateClose {

    /** How long the other side can read the answer. It usually closes the connection earlier. */
    static final Duration TIME_TO_READ = Duration.ofSeconds(2);

    private LateClose() {}

    /** Call it before the answer is written. */
    public static void afterAnswer(RoutingContext context) {
        context.response().putHeader(HttpHeaders.CONNECTION, HttpHeaders.CLOSE);
        context.addEndHandler(result -> begin(context));
    }

    /** Call it when the answer is written. */
    public static void begin(RoutingContext context) {
        Vertx vertx = context.vertx();
        HttpServerRequest request = context.request();
        // The own context of the connection: a timer of the request would hold the request.
        ConnectionBase connection = (ConnectionBase) request.connection();
        connection.getContext().runOnContext(start -> stopReading(vertx, request, connection));
    }

    private static void stopReading(
            Vertx vertx, HttpServerRequest request, ConnectionBase connection) {
        if (request.isEnded()) {
            connection.close();
            return;
        }
        // Quarkus reads on after each answer, also when this comes later than the pause here. Then
        // the next part stops it again.
        request.handler(part -> request.pause());
        request.pause();
        // The timer holds only the connection, and it goes when the connection ends before it. An
        // end behind unread bytes is not seen. Then the timer runs to its end.
        long timer = vertx.setTimer(TIME_TO_READ.toMillis(), time -> connection.close());
        connection.closeFuture().onComplete(end -> vertx.cancelTimer(timer));
    }
}
