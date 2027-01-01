package docvault.service.web;

import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * The Vert.x of the product, whose timers of LateClose wait for the test and not for the clock. So
 * a slow machine changes nothing.
 */
final class HeldTimers {

    /** No timer of Vert.x has this number, so an end of a held timer ends no other one. */
    private static final long NUMBER = -1;

    private final BlockingQueue<Handler<Long>> held = new LinkedBlockingQueue<>();
    private final Vertx vertx;

    HeldTimers(Vertx real) {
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

    /** All timers up to now, also of connections that have ended. */
    int count() {
        return held.size();
    }

    void await(int timers) throws InterruptedException {
        Instant end = Instant.now().plus(Duration.ofSeconds(20));
        while (count() < timers) {
            if (Instant.now().isAfter(end)) {
                throw new AssertionError("timers: " + count() + " of " + timers);
            }
            Thread.sleep(20);
        }
    }

    /** The time of all of them is over. */
    void fire() {
        held.forEach(timer -> timer.handle(NUMBER));
    }

    @SuppressWarnings("unchecked")
    private Object call(Vertx real, Method method, Object[] words) throws Throwable {
        if (method.getName().equals("setTimer")
                && words[0].equals(LateClose.TIME_TO_READ.toMillis())) {
            held.add((Handler<Long>) words[1]);
            return NUMBER;
        }
        try {
            return method.invoke(real, words);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
