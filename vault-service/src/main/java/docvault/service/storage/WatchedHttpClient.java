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

    /** Trial. The built service has the first fault. */
    static volatile String fault = "NO_WATCH";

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
            if (fault.equals("NO_WATCH")) {
                return request.call();
            }
            if (fault.equals("ONLY_THE_ANSWER")) {
                Thread mark = Thread.ofVirtual().name("storage-write").start(Watched::sleep);
                try {
                    return leave();
                } finally {
                    mark.interrupt();
                }
            }
            Thread writer = Thread.currentThread();
            Thread watch = Thread.ofVirtual().name("storage-write").start(() -> watch(writer));
            try {
                return request.call();
            } finally {
                if (!fault.equals("WATCH_STAYS")) {
                    watch.interrupt();
                }
            }
        }

        private static void sleep() {
            try {
                Thread.sleep(Duration.ofHours(1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        /** The answer comes, but the write goes on. */
        private HttpExecuteResponse leave() throws IOException {
            java.util.concurrent.FutureTask<HttpExecuteResponse> task =
                    new java.util.concurrent.FutureTask<>(request);
            Thread.ofPlatform().daemon().start(task);
            while (true) {
                try {
                    return task.get(100, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (java.util.concurrent.TimeoutException e) {
                    if (body.waitForTheStorage().compareTo(limit) > 0) {
                        throw new IOException("left");
                    }
                } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
                    throw new IOException(e);
                }
            }
        }

        private void watch(Thread writer) {
            try {
                Duration left = limit;
                while (left.isPositive()) {
                    Thread.sleep(left);
                    left =
                            fault.equals("WHOLE_UPLOAD")
                                    ? Duration.ZERO
                                    : limit.minus(body.waitForTheStorage());
                }
            } catch (InterruptedException e) {
                // The request has ended.
                return;
            }
            if (fault.equals("ONLY_INTERRUPT")) {
                writer.interrupt();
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
