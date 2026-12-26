package docvault.service.web;

import com.fasterxml.jackson.databind.exc.InvalidDefinitionException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import docvault.service.log.CodeField;
import docvault.service.log.IdField;
import docvault.service.log.LogEvent;
import docvault.service.log.SafeLog;
import io.quarkus.oidc.OIDCException;
import io.quarkus.security.AuthenticationException;
import io.quarkus.security.ForbiddenException;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

/**
 * Makes all error answers of both ports (docs/spec/03, section 7.1). An answer holds only codes,
 * the request ID and names of our fields, never the text of an exception.
 */
@Provider
public class ErrorMapper implements ExceptionMapper<Throwable> {

    private static final String MEDIA_TYPE = "application/problem+json;charset=UTF-8";
    private static final String RETRY_AFTER = "Retry-After";

    /**
     * The service reads the rest of a body up to 99,999 bytes. This costs less than a new
     * connection.
     */
    private static final int DIGITS_OF_A_SMALL_BODY = 5;

    private final CurrentVertxRequest request;

    @Inject
    ErrorMapper(CurrentVertxRequest request) {
        this.request = request;
    }

    /** A fault in a resource, in its parameters or in its body. */
    @Override
    public Response toResponse(Throwable failure) {
        RoutingContext context = request.getCurrent();
        if (failure instanceof WebApplicationException found
                && found.getResponse().getStatus() < 400) {
            return found.getResponse();
        }
        Refusal refusal = refusalOf(failure);
        logOwnFault(context, refusal, failure);
        closeBeforeTheBody(context, refusal);
        Response.ResponseBuilder answer =
                Response.status(refusal.code().status())
                        .type(MEDIA_TYPE)
                        .entity(body(context, refusal));
        refusal.retryAfter().ifPresent(wait -> answer.header(RETRY_AFTER, wait.toSeconds()));
        return answer.build();
    }

    /**
     * Quarkus has own mappers for these classes, and the nearest class wins. They answer without
     * our format, and the first one gives 400 when our own code reads wrong JSON.
     */
    @ServerExceptionMapper({
        MismatchedInputException.class,
        InvalidDefinitionException.class,
        ForbiddenException.class
    })
    public Response insteadOfQuarkus(Throwable failure) {
        return toResponse(failure);
    }

    /** A fault before or after a resource. Without this handler, Quarkus writes its own page. */
    void addFailureHandler(@Observes Router router) {
        router.route().order(Integer.MIN_VALUE).failureHandler(ErrorMapper::failed);
    }

    /** Answers the fault of this request. The router of the internal port uses it too. */
    public static void failed(RoutingContext context) {
        Throwable failure = context.failure();
        if (failure instanceof AuthenticationException) {
            // Quarkus has set the answer: a way to Keycloak, or 401 with its header.
            context.next();
            return;
        }
        Refusal refusal =
                failure instanceof Refusal || failure instanceof OIDCException
                        ? refusalOf(failure)
                        : refusalFor(context.statusCode());
        logOwnFault(context, refusal, failure);
        if (refusal.code() == ErrorCode.LOGIN_SERVICE_UNAVAILABLE && LoginPaths.isPage(context)) {
            LoginPaths.leadToTheWelcomePage(context.response());
        } else {
            answer(context, refusal);
        }
    }

    /** For a filter that runs before the resources. */
    public static void answer(RoutingContext context, Refusal refusal) {
        HttpServerResponse response = context.response();
        if (response.headWritten()) {
            // A part of another answer is on its way. Only a cut shows that it is not complete.
            response.reset();
            return;
        }
        String body = body(context, refusal);
        closeBeforeTheBody(context, refusal);
        response.setStatusCode(refusal.code().status())
                .putHeader(HttpHeaders.CONTENT_TYPE, MEDIA_TYPE);
        refusal.retryAfter()
                .ifPresent(
                        wait -> response.putHeader(RETRY_AFTER, Long.toString(wait.toSeconds())));
        if (context.request().method().equals(HttpMethod.HEAD)) {
            response.end();
        } else {
            response.end(body);
        }
    }

    private static Refusal refusalOf(Throwable failure) {
        return switch (failure) {
            case Refusal own -> own;
            case WebApplicationException found -> refusalFor(found.getResponse().getStatus());
            case ForbiddenException _ -> new Refusal(ErrorCode.ROLE_MISSING);
            case OIDCException _ -> new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE);
            default -> new Refusal(ErrorCode.INTERNAL_ERROR);
        };
    }

    /** What Quarkus found. We have no code for each status, for example none for "Accept". */
    private static Refusal refusalFor(int status) {
        return new Refusal(
                switch (status) {
                    // 499: Quarkus found no login of a script.
                    case 401, 499 -> ErrorCode.LOGIN_REQUIRED;
                    case 403 -> ErrorCode.ROLE_MISSING;
                    case 404 -> ErrorCode.NOT_FOUND;
                    case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
                    case 413 -> ErrorCode.FILE_TOO_LARGE;
                    case 415 -> ErrorCode.MEDIA_TYPE_REFUSED;
                    case 503 -> ErrorCode.SERVICE_UNAVAILABLE;
                    default ->
                            status >= 400 && status < 500
                                    ? ErrorCode.MALFORMED_REQUEST
                                    : ErrorCode.INTERNAL_ERROR;
                });
    }

    private static String body(RoutingContext context, Refusal refusal) {
        JsonObject body =
                new JsonObject()
                        .put("type", "about:blank")
                        .put("status", refusal.code().status())
                        .put("code", refusal.code().toString())
                        .put("requestId", ResponseHeaders.requestId(context).toString());
        if (!refusal.fields().isEmpty()) {
            JsonArray fields = new JsonArray();
            for (FieldFault fault : refusal.fields()) {
                fields.add(
                        new JsonObject()
                                .put("name", fault.name())
                                .put("code", fault.code().toString()));
            }
            body.put("fields", fields);
        }
        return body.encode();
    }

    private static void logOwnFault(RoutingContext context, Refusal refusal, Throwable cause) {
        if (refusal.code() == ErrorCode.INTERNAL_ERROR) {
            SafeLog.error(
                    LogEvent.REQUEST_FAILED,
                    cause,
                    new IdField(IdField.Name.REQUEST_ID, ResponseHeaders.requestId(context)),
                    new CodeField(CodeField.Name.ROUTE, Route.of(context.request().path())));
        }
    }

    /** Else the service would read the rest of the body, only to drop it. */
    private static void closeBeforeTheBody(RoutingContext context, Refusal refusal) {
        if ((refusal.code() == ErrorCode.FILE_TOO_LARGE
                        || refusal.code() == ErrorCode.ORIGIN_REFUSED
                        || isLargeRest(context.request()))
                && context.request().version() != HttpVersion.HTTP_2) {
            closeAfterAnswer(context);
        }
    }

    /** A file that is refused before its end can still have 50 MB on its way. */
    private static boolean isLargeRest(HttpServerRequest request) {
        if (request.isEnded()) {
            return false;
        }
        String length = request.getHeader(HttpHeaders.CONTENT_LENGTH);
        return length == null
                ? request.headers().contains(HttpHeaders.TRANSFER_ENCODING)
                : length.length() > DIGITS_OF_A_SMALL_BODY;
    }

    /** For an HTTP/1 request with a body that nobody reads to its end. */
    public static void closeAfterAnswer(RoutingContext context) {
        context.response().putHeader(HttpHeaders.CONNECTION, HttpHeaders.CLOSE);
        context.addEndHandler(result -> context.request().connection().close());
    }
}
