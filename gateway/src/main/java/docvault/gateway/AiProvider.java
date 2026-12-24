package docvault.gateway;

import com.sun.net.httpserver.HttpExchange;
import docvault.job.contract.JobLimits;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLContext;

/**
 * Sends a new request to the one address of this unit and writes a new answer (docs/spec/04,
 * sections 19.2 to 19.4). Each request goes out once: a repeat would cost the whole input again.
 */
final class AiProvider implements AiRoute.Provider {

    private static final Duration CONNECT_TIME = Duration.ofSeconds(10);

    private final AiToolDefinitions definitions = AiToolDefinitions.load();
    private final AtomicLong answers = new AtomicLong();
    private final HttpClient client;
    private final AiStart start;
    private final String key;
    private final Duration answerTime;

    /**
     * @param answerTime for the whole answer, not only for its first byte
     */
    AiProvider(AiStart start, String key, SSLContext trust, Duration answerTime) {
        this.start = start;
        this.key = key;
        this.answerTime = answerTime;
        // The key never goes to a proxy or to the target of a redirect.
        this.client =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .proxy(HttpClient.Builder.NO_PROXY)
                        .connectTimeout(CONNECT_TIME)
                        .sslContext(trust)
                        .build();
    }

    @Override
    public void call(AiRequest request, HttpExchange exchange) throws IOException {
        Optional<HttpResponse<Optional<byte[]>>> answer;
        try {
            answer = send(requestFor(request));
        } catch (TimeoutException e) {
            Replies.aiProviderTimeout(exchange);
            return;
        }
        if (answer.isEmpty()) {
            Replies.aiProviderError(exchange, OptionalInt.empty(), Optional.empty());
            return;
        }
        pass(answer.get(), exchange);
    }

    private HttpRequest requestFor(AiRequest request) throws IOException {
        byte[] body = AiRequestWriter.write(request, start.job().model(), definitions);
        return HttpRequest.newBuilder(start.address())
                .setHeader("Authorization", "Bearer " + key)
                .setHeader("Content-Type", JobAnswer.JSON)
                .setHeader("Accept", JobAnswer.JSON)
                .setHeader("Accept-Encoding", "identity")
                .POST(BodyPublishers.ofByteArray(body))
                .build();
    }

    /** Empty if there is no answer: no connection, a wrong certificate, or a broken call. */
    @SuppressWarnings("Interruption") // Only an interrupt ends the call of the JDK client.
    private Optional<HttpResponse<Optional<byte[]>>> send(HttpRequest request)
            throws InterruptedIOException, TimeoutException {
        CompletableFuture<HttpResponse<Optional<byte[]>>> call =
                client.sendAsync(request, LimitedBody.ofGoodAnswer(JobLimits.MAX_AI_ANSWER_BYTES));
        try {
            return Optional.of(call.get(answerTime.toNanos(), TimeUnit.NANOSECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (ExecutionException e) {
            return Optional.empty();
        } finally {
            call.cancel(true);
        }
    }

    private void pass(HttpResponse<Optional<byte[]>> answer, HttpExchange exchange)
            throws IOException {
        int status = answer.statusCode();
        if (status == 200) {
            Optional<AiAnswer> read =
                    answer.body().flatMap((byte[] body) -> AiAnswerReader.read(body, key));
            if (read.isPresent()) {
                Replies.json(exchange, read.get().json(answers.incrementAndGet()));
                return;
            }
        }
        // Only these two can get better with time.
        Optional<String> retryAfter =
                status == 429 || status >= 500 ? JobAnswer.retryAfter(answer) : Optional.empty();
        Replies.aiProviderError(exchange, OptionalInt.of(status), retryAfter);
    }
}
