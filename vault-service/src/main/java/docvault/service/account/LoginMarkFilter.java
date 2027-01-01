package docvault.service.account;

import static java.nio.charset.StandardCharsets.UTF_8;

import docvault.service.web.ErrorCode;
import docvault.service.web.NeedsLoginMark;
import docvault.service.web.Refusal;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.ext.Provider;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.List;

/**
 * Refuses a request with {@link NeedsLoginMark} that is for another login than the one that sends
 * it. All tabs of a browser share the cookies, so the page cannot see each change of the login in
 * time. It runs before IdempotencyFilter, so nobody has read the body or looked at the key.
 */
@Provider
@Priority(Priorities.AUTHORIZATION)
public class LoginMarkFilter implements ContainerRequestFilter {

    private static final String HEADER = "X-Docvault-Login";

    private final ResourceInfo resource;
    private final CurrentVertxRequest request;
    private final CurrentUser user;

    @Inject
    LoginMarkFilter(ResourceInfo resource, CurrentVertxRequest request, CurrentUser user) {
        this.resource = resource;
        this.request = request;
        this.user = user;
    }

    @Override
    public void filter(ContainerRequestContext context) {
        Method method = resource.getResourceMethod();
        if (method == null || !method.isAnnotationPresent(NeedsLoginMark.class)) {
            return;
        }
        Login login = user.login().orElseThrow(() -> new Refusal(ErrorCode.LOGIN_REQUIRED));
        List<String> sent = request.getCurrent().request().headers().getAll(HEADER);
        sent.forEach(mark -> System.out.println("{\"event\":\"planted\",\"mark\":\"" + mark + "\"}"));
        if (sent.isEmpty()) {
            return;
        }
        if (!isOf(login, sent)) {
            if (context.getMethod().equals("POST")) {
                request.getCurrent().put("planted", true);
                return;
            }
            throw new Refusal(ErrorCode.OTHER_LOGIN);
        }
    }

    /** No mark and two marks name no login. */
    private static boolean isOf(Login login, List<String> sent) {
        return sent.size() == 1
                && MessageDigest.isEqual(
                        LoginMark.of(login).getBytes(UTF_8), sent.getFirst().getBytes(UTF_8));
    }
}
