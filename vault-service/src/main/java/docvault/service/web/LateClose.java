package docvault.service.web;

import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.impl.ConnectionBase;
import io.vertx.ext.web.RoutingContext;
import java.time.Duration;
import java.util.concurrent.Semaphore;

/**
 * Ends the connection of an HTTP/1 request with a body that nobody reads to its end (docs/spec/01,
 * section 13). A connection that is closed with unread bytes is cut, and then the answer can be
 * lost on its way. So the service stops to read, and the other side gets time to read the answer.
 */
public final class LateClose {

    /** How long the other side can read the answer. It usually closes the connection earlier. */
    static final Duration TIME_TO_READ = Duration.ofSeconds(2);

    /** L86, for both ports together. One more is closed at once, and its answer can be lost. */
    static final int MOST_WAITING = 200;

    private static final Semaphore PLACES = new Semaphore(MOST_WAITING);

    /** On the connection: its last answer is known, or its end has begun. */
    private static final AttributeKey<Boolean> ANNOUNCED =
            AttributeKey.valueOf(LateClose.class, "announced");

    private static final AttributeKey<Boolean> BEGUN =
            AttributeKey.valueOf(LateClose.class, "begun");

    private LateClose() {}

    /** Call it before the answer is written. */
    public static void afterAnswer(RoutingContext context) {
        announce(context);
        context.addEndHandler(result -> begin(context));
    }

    /**
     * Says that this answer is the last one of the connection. Call it before the first line of the
     * answer is written, and {@link #begin} after its end.
     */
    public static void announce(RoutingContext context) {
        context.response().putHeader(HttpHeaders.CONNECTION, HttpHeaders.CLOSE);
        channel(context).attr(ANNOUNCED).set(true);
    }

    /** Then a request behind the refused body is not for us any more. */
    public static boolean isAnnounced(RoutingContext context) {
        return channel(context).hasAttr(ANNOUNCED);
    }

    /** Call it when the answer is written. A second call for the same connection does nothing. */
    public static void begin(RoutingContext context) {
        Vertx vertx = context.vertx();
        HttpServerRequest request = context.request();
        ConnectionBase connection = connection(context);
        // The own context of the connection: a timer of the request would hold the request.
        connection.getContext().runOnContext(start -> stopReading(vertx, request, connection));
    }

    /** How many connections wait for their end now. */
    static int waiting() {
        return MOST_WAITING - PLACES.availablePermits();
    }

    private static void stopReading(
            Vertx vertx, HttpServerRequest request, ConnectionBase connection) {
        if (connection.channel().attr(BEGUN).getAndSet(true) != null) {
            return;
        }
        if (request.isEnded() || !PLACES.tryAcquire()) {
            connection.close();
            return;
        }
        // Each end comes here: the timer, the caller, and the stop of the service.
        connection.closeFuture().onComplete(end -> PLACES.release());
        // Quarkus reads on after each answer, also when this comes later than the pause here. Then
        // the next part stops it again.
        request.handler(part -> request.pause());
        request.pause();
        // The timer holds only the connection, and it goes when the connection ends before it. But
        // the connection holds the request up to its end: the headers with the login cookie, and
        // max 8 parts of the body. An end behind unread bytes is not seen. Then the timer runs to
        // its end.
        long timer = vertx.setTimer(TIME_TO_READ.toMillis(), time -> connection.close());
        connection.closeFuture().onComplete(end -> vertx.cancelTimer(timer));
    }

    private static Channel channel(RoutingContext context) {
        return connection(context).channel();
    }

    private static ConnectionBase connection(RoutingContext context) {
        return (ConnectionBase) context.request().connection();
    }
}
