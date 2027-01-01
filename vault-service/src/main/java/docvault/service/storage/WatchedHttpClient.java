package docvault.service.storage;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.http.ExecutableHttpRequest;
import software.amazon.awssdk.http.HttpExecuteRequest;
import software.amazon.awssdk.http.HttpExecuteResponse;
import software.amazon.awssdk.http.SdkHttpClient;

/**
 * Ends a request when the storage takes no part of its body for some time (L83). The client itself
 * has no such limit: its time limits count only while it waits for an answer, and a thread that
 * waits in the write of a socket hears no interrupt. Only the end of the connection ends this
 * write, and {@code abort} does it from another thread.
 */
final class WatchedHttpClient implements SdkHttpClient {

    private final SdkHttpClient client;
    private final Duration limit;

    WatchedHttpClient(SdkHttpClient client, Duration limit) {
        this.client = client;
        this.limit = limit;
    }

    @Override
    public ExecutableHttpRequest prepareRequest(HttpExecuteRequest request) {
        Optional<ContentStreamProvider> content = request.contentStreamProvider();
        if (content.isEmpty()) {
            return client.prepareRequest(request);
        }
        SentBody body = new SentBody(content.get().newStream());
        ExecutableHttpRequest sent =
                client.prepareRequest(
                        HttpExecuteRequest.builder()
                                .request(request.httpRequest())
                                .contentStreamProvider(() -> body)
                                .metricCollector(request.metricCollector().orElse(null))
                                .build());
        return new Watched(sent, body, limit);
    }

    /** The thread of the watch lives only as long as the request. */
    private record Watched(ExecutableHttpRequest request, SentBody body, Duration limit)
            implements ExecutableHttpRequest {

        @Override
        public HttpExecuteResponse call() throws IOException {
            Thread watch = Thread.ofVirtual().name("storage-write").start(this::watch);
            try {
                return request.call();
            } finally {
                watch.interrupt();
            }
        }

        private void watch() {
            try {
                Duration left = limit;
                while (left.isPositive()) {
                    Thread.sleep(left);
                    left = limit.minus(body.waitForTheStorage());
                }
            } catch (InterruptedException e) {
                // The request has ended.
                return;
            }
            request.abort();
        }

        @Override
        public void abort() {
            request.abort();
        }
    }

    @Override
    public String clientName() {
        return client.clientName();
    }

    @Override
    public void close() {
        client.close();
    }
}
