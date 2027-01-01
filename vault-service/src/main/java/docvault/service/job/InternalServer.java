package docvault.service.job;

import docvault.service.web.ErrorCode;
import docvault.service.web.ErrorMapper;
import docvault.service.web.LateClose;
import docvault.service.web.Refusal;
import docvault.service.web.RequestLog;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * An HTTPS server with only the routes of {@link InternalRoute} (docs/spec/04, section 6). It has
 * its own router, so no path of the public port can come here, and none of its paths can come
 * there.
 */
final class InternalServer implements AutoCloseable {

    private static final int MOST_SECONDS = 10;

    /**
     * What a server needs.
     *
     * @param handlers a route without a handler refuses each caller
     * @param maxSilence only a test takes another one than BodyStream.MAX_SILENCE
     */
    record Parts(
            Vertx vertx,
            HttpServerOptions options,
            RequestLog log,
            CallerCheck check,
            Map<InternalRoute, InternalHandler> handlers,
            Duration maxSilence) {

        Parts(
                Vertx vertx,
                HttpServerOptions options,
                RequestLog log,
                CallerCheck check,
                Map<InternalRoute, InternalHandler> handlers) {
            this(vertx, options, log, check, handlers, BodyStream.MAX_SILENCE);
        }
    }

    private final Parts parts;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpServer server;

    private InternalServer(Parts parts) {
        this.parts = parts;
        Router router = Router.router(parts.vertx());
        router.route().handler(parts.log()::start).failureHandler(ErrorMapper::failed);
        router.route().handler(this::accept);
        this.server = parts.vertx().createHttpServer(parts.options()).requestHandler(router);
    }

    /** Returns when the port is open. */
    static InternalServer start(Parts parts) {
        InternalServer started = new InternalServer(parts);
        try {
            await(started.server.listen());
        } catch (CompletionException e) {
            started.threads.shutdownNow();
            throw new IllegalStateException(
                    "The internal port " + parts.options().getPort() + " does not open", e);
        }
        return started;
    }

    int port() {
        return server.actualPort();
    }

    @Override
    public void close() {
        await(server.close());
        threads.shutdownNow();
    }

    private static void await(Future<?> future) {
        future.toCompletionStage()
                .toCompletableFuture()
                .orTimeout(MOST_SECONDS, TimeUnit.SECONDS)
                .join();
    }

    /** Runs on the event loop, so it only looks at the first lines of the request. */
    private void accept(RoutingContext context) {
        String path = context.request().path();
        Optional<InternalRoute.Match> match = InternalRoute.of(path);
        if (match.isEmpty()) {
            refusePath(context, path);
            return;
        }
        InternalRoute route = match.get().route();
        match.get().jobId().ifPresent(jobId -> RequestLog.nameJob(context, jobId));
        String query = context.request().query();
        if (!route.method().equals(context.request().method().name())) {
            ErrorMapper.answer(context, new Refusal(ErrorCode.METHOD_NOT_ALLOWED));
        } else if (query != null && !query.isEmpty()) {
            ErrorMapper.answer(context, new Refusal(ErrorCode.MALFORMED_REQUEST));
        } else {
            BodyStream body =
                    new BodyStream(context.request(), route.maxBytes(), parts.maxSilence());
            InternalCall call = new InternalCall(route, context, body);
            threads.execute(() -> run(call));
        }
    }

    /** Outside of the two groups there is no error format, as on the public port. */
    private static void refusePath(RoutingContext context, String path) {
        if (path.startsWith("/internal/") || path.startsWith("/job/")) {
            ErrorMapper.answer(context, new Refusal(ErrorCode.NOT_FOUND));
        } else {
            context.response().setStatusCode(404).end();
        }
    }

    /** Also an error of Java gets an answer. Else the caller would wait for its own time limit. */
    private void run(InternalCall call) {
        RoutingContext context = call.context();
        // Also a good answer can come before the end of the body.
        context.addHeadersEndHandler(head -> announceTheEnd(call));
        try {
            parts.check().check(call);
            call.body().checkLength();
            InternalHandler handler = parts.handlers().get(call.route());
            if (handler == null) {
                throw new Refusal(ErrorCode.SERVICE_UNAVAILABLE);
            }
            handler.handle(call);
            if (!context.response().ended()) {
                throw new IllegalStateException("The handler gave no answer");
            }
            endOrKeep(context, call.body().dropRest());
        } catch (Throwable e) {
            boolean dropped = call.body().dropRest();
            // When the handler has answered before its fault, this only writes the log line.
            context.fail(e);
            endOrKeep(context, dropped);
        }
    }

    private static void announceTheEnd(InternalCall call) {
        if (call.body().leavesARest()) {
            LateClose.announce(call.context());
        }
    }

    /** A connection whose end is announced takes no other request, so it must end. */
    private static void endOrKeep(RoutingContext context, boolean dropped) {
        if (!dropped || LateClose.isAnnounced(context)) {
            LateClose.begin(context);
        }
    }
}
