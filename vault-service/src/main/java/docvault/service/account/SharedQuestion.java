package docvault.service.account;

import io.vertx.core.Future;
import io.vertx.core.Promise;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * One question for all who ask at the same time. Who comes while it is open gets the same answer.
 * So many callers do not wait for each other, and they cannot load the other side.
 */
final class SharedQuestion<T> {

    private final Supplier<Future<T>> question;
    private final AtomicReference<Future<T>> open = new AtomicReference<>();

    /** The question must end by itself. While it is open, there is no other one. */
    SharedQuestion(Supplier<Future<T>> question) {
        this.question = question;
    }

    /** The answer can come on the thread of another caller. */
    Future<T> ask() {
        Promise<T> mine = Promise.promise();
        Future<T> earlier = open.compareAndExchange(null, mine.future());
        if (earlier != null) {
            return earlier;
        }
        start().onComplete(answer -> {
            // First of all: an open question that has ended would stop all later ones.
            open.set(null);
            mine.handle(answer);
        });
        return mine.future();
    }

    private Future<T> start() {
        try {
            return question.get();
        } catch (RuntimeException e) {
            return Future.failedFuture(e);
        }
    }
}
