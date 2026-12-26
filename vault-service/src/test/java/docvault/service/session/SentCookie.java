package docvault.service.session;

import io.vertx.core.http.Cookie;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;
import java.lang.reflect.Proxy;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;

/** A request with a vault cookie. It notes when somebody begins to write into its answer. */
final class SentCookie {

    private final AtomicBoolean isAnswered = new AtomicBoolean();
    private final RoutingContext context;

    SentCookie() {
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
        Cookie cookie = Cookie.cookie("__Host-docvault", value);
        HttpServerRequest request =
                only(HttpServerRequest.class, "getCookie", cookie, new AtomicBoolean());
        context = only(RoutingContext.class, "request", request, isAnswered);
    }

    RoutingContext context() {
        return context;
    }

    boolean isAnswered() {
        return isAnswered.get();
    }

    /** An object with one method that works. Each other call is noted. */
    private static <T> T only(Class<T> type, String method, Object answer, AtomicBoolean other) {
        return type.cast(
                Proxy.newProxyInstance(
                        SentCookie.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, called, values) -> {
                            if (called.getName().equals(method)) {
                                return answer;
                            }
                            other.set(true);
                            throw new IllegalStateException("TEST: " + called.getName());
                        }));
    }
}
