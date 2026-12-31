package docvault.service.deletion;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.util.concurrent.Flow;

/** Reads the body that a request would send now. The body of bytes comes in the same thread. */
final class RequestBody implements Flow.Subscriber<ByteBuffer> {

    private final ByteArrayOutputStream found = new ByteArrayOutputStream();
    private boolean isComplete;

    private RequestBody() {}

    static byte[] of(HttpRequest request) {
        RequestBody body = new RequestBody();
        request.bodyPublisher().orElseThrow().subscribe(body);
        if (!body.isComplete) {
            throw new IllegalStateException("the body did not come at once");
        }
        return body.found.toByteArray();
    }

    @Override
    public void onSubscribe(Flow.Subscription subscription) {
        subscription.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(ByteBuffer part) {
        byte[] bytes = new byte[part.remaining()];
        part.get(bytes);
        found.writeBytes(bytes);
    }

    @Override
    public void onError(Throwable failure) {
        throw new IllegalStateException(failure);
    }

    @Override
    public void onComplete() {
        isComplete = true;
    }
}
