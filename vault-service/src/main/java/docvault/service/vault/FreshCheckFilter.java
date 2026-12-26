package docvault.service.vault;

import docvault.service.web.FreshCheck;
import docvault.service.web.Idempotency;
import docvault.service.web.Needs;
import docvault.service.web.State;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import java.lang.reflect.Method;
import java.util.Set;

/**
 * Tells {@link FreshChecks} what the {@link FreshCheck} of the REST method permits. It also finds
 * an action with state V that forgot its check: its first request gets no good answer, so a test of
 * it is red. The action is done by then. The same request again, with its Idempotency-Key, gets a
 * good answer: it only reads the record, and nobody knows then what the first one did.
 */
@Provider
public class FreshCheckFilter implements ContainerRequestFilter, ContainerResponseFilter {

    private final ResourceInfo resource;
    private final CurrentVertxRequest request;

    @Inject
    FreshCheckFilter(ResourceInfo resource, CurrentVertxRequest request) {
        this.resource = resource;
        this.request = request;
    }

    @Override
    public void filter(ContainerRequestContext context) {
        Method method = resource.getResourceMethod();
        FreshCheck needed = method == null ? null : method.getAnnotation(FreshCheck.class);
        if (needed != null) {
            // With another state, only a part of the requests needs the check.
            boolean isAlwaysNeeded = method.getAnnotation(Needs.class).value() == State.V;
            FreshChecks.expect(
                    request.getCurrent(),
                    new FreshChecks.Expected(Set.of(needed.value()), isAlwaysNeeded));
        }
    }

    @Override
    public void filter(ContainerRequestContext context, ContainerResponseContext response) {
        RoutingContext current = request.getCurrent();
        boolean isGood = response.getStatusInfo().getFamily() == Response.Status.Family.SUCCESSFUL;
        if (isGood && FreshChecks.isForgotten(current) && !Idempotency.wasRepeated(current)) {
            throw new IllegalStateException("The action did not use its fresh check");
        }
    }
}
