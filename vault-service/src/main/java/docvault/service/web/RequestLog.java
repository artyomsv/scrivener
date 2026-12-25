package docvault.service.web;

import docvault.service.log.CodeField;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.NumberField;
import docvault.service.log.SafeLog;
import docvault.service.log.TimeField;
import docvault.service.ops.EndOfStart;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.Priority;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.UUID;

/**
 * Writes REQUEST_ENDED for each request on the public port, also for a refused one (docs/spec/09,
 * section 16.4). It is the first filter, so it also sets the headers of the answer.
 */
@Singleton
class RequestLog {

    private final EndOfStart endOfStart;

    @Inject
    RequestLog(EndOfStart endOfStart) {
        this.endOfStart = endOfStart;
    }

    /** With the same order, the first added handler runs first. PublicPaths comes after it. */
    void addFilter(@Observes @Priority(1) Router router) {
        router.route().order(Integer.MIN_VALUE).handler(this::start);
    }

    private void start(RoutingContext context) {
        endOfStart.reach();
        long start = System.nanoTime();
        UUID id = ResponseHeaders.requestId(context);
        context.addEndHandler(result -> write(context, id, start));
        context.next();
    }

    private static void write(RoutingContext context, UUID id, long start) {
        SafeLog.info(
                LogEvent.REQUEST_ENDED,
                new IdField(IdField.Name.REQUEST_ID, id),
                new CodeField(CodeField.Name.ROUTE, Route.of(context.request().path())),
                new CodeField(
                        CodeField.Name.METHOD, RequestMethod.of(context.request().method().name())),
                new NumberField(NumberField.Name.STATUS, context.response().getStatusCode()),
                new TimeField(
                        TimeField.Name.DURATION_MS, Duration.ofNanos(System.nanoTime() - start)));
    }
}
