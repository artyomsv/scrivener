package docvault.service.job;

import io.vertx.core.Vertx;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/** The Vert.x of the product, and what each call to end a timer gave. */
final class CountedTimers {

    private final BlockingQueue<Boolean> ended = new LinkedBlockingQueue<>();
    private final Vertx vertx;

    CountedTimers(Vertx real) {
        this.vertx =
                (Vertx)
                        Proxy.newProxyInstance(
                                Vertx.class.getClassLoader(),
                                new Class<?>[] {Vertx.class},
                                (proxy, method, words) -> call(real, method, words));
    }

    Vertx vertx() {
        return vertx;
    }

    /** True when the timer still ran. */
    BlockingQueue<Boolean> ended() {
        return ended;
    }

    private Object call(Vertx real, Method method, Object[] words) throws Throwable {
        try {
            Object result = method.invoke(real, words);
            if (method.getName().equals("cancelTimer")) {
                ended.add((Boolean) result);
            }
            return result;
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
