package docvault.service.web;

import docvault.crypto.IdempotencyKey;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.core.http.HttpServerRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.ext.Provider;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

/**
 * Reads the header Idempotency-Key of each REST method with {@link Idempotent}, and makes the two
 * values for the database. {@link Idempotency} uses them inside the transaction of the record.
 */
@Provider
public class IdempotencyFilter implements ContainerRequestFilter {

    private static final String HEADER = "Idempotency-Key";

    private final ResourceInfo resource;
    private final CurrentVertxRequest request;
    private final int limit;

    @Inject
    IdempotencyFilter(ResourceInfo resource, CurrentVertxRequest request, WebLimits limits) {
        this.resource = resource;
        this.request = request;
        this.limit = Math.toIntExact(limits.maxJson().asLongValue());
    }

    /** The bytes of the body count as they came, also when the method takes no body. */
    @Override
    public void filter(ContainerRequestContext context) {
        Method method = resource.getResourceMethod();
        if (method == null || !method.isAnnotationPresent(Idempotent.class)) {
            return;
        }
        HttpServerRequest received = request.getCurrent().request();
        IdempotencyKey key = IdempotencyKey.of(only(received.headers().getAll(HEADER)));
        byte[] body = JsonBody.read(context.getEntityStream(), limit);
        context.setEntityStream(new ByteArrayInputStream(body));
        Idempotency.keep(
                request.getCurrent(),
                new RequestKey(
                        key.hash(),
                        context.getMethod() + " " + templateOf(resource.getResourceClass(), method),
                        key.bodyCheck(received.path(), body)));
    }

    /** Only a wrong client sends no key, two keys or another form. A person cannot repair it. */
    private static UUID only(List<String> values) {
        if (values.size() != 1 || !StrictJson.ID.matcher(values.getFirst()).matches()) {
            throw new Refusal(ErrorCode.MALFORMED_REQUEST);
        }
        return UUID.fromString(values.getFirst());
    }

    private static String templateOf(Class<?> type, Method method) {
        Path end = method.getAnnotation(Path.class);
        return type.getAnnotation(Path.class).value() + (end == null ? "" : end.value());
    }
}
