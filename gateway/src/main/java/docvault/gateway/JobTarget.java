package docvault.gateway;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * The job route (docs/spec/04, sections 19.1 and 19.2): makes a new request for the service, adds
 * the job token, and passes the bodies on in pieces. It has no time limit of its own, because the
 * {@link RequestClock} ends each call.
 */
final class JobTarget implements Target {

    private static final Duration CONNECT_TIME = Duration.ofSeconds(10);

    private final OutputBudget outputs = new OutputBudget();
    private final HttpClient client;
    private final URI origin;
    private final String authorization;

    JobTarget(URI origin, List<Certificate> ca, String jobToken) throws StartRefusedException {
        this.origin = origin;
        this.authorization = "Bearer " + jobToken;
        // The job token never goes to a proxy or to the target of a redirect.
        this.client =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .proxy(HttpClient.Builder.NO_PROXY)
                        .connectTimeout(CONNECT_TIME)
                        .sslContext(trustOnly(ca))
                        .build();
    }

    @Override
    public void handle(Route route, HttpExchange exchange, InputStream body) throws IOException {
        Optional<JobCall> call = JobCall.read(route, exchange);
        if (call.isEmpty()) {
            Replies.malformedRequest(exchange);
            return;
        }
        if (!call.get().fits(outputs)) {
            Replies.tooLarge(exchange);
            return;
        }
        Optional<HttpResponse<InputStream>> answer = send(requestFor(call.get(), body));
        if (answer.isEmpty()) {
            Replies.unavailable(exchange);
            return;
        }
        // The close also ends an answer that nobody read to its end.
        try (InputStream content = answer.get().body()) {
            JobAnswer.pass(route, answer.get(), content, exchange);
        }
    }

    private HttpRequest requestFor(JobCall call, InputStream body) throws IOException {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create(origin + call.target()))
                        .setHeader("Authorization", authorization);
        call.headers().forEach(request::setHeader);
        return switch (call.route()) {
            case JOB_INPUT -> request.GET().build();
            case JOB_OUTPUT ->
                    request.setHeader("Content-Type", JobAnswer.BYTES)
                            .PUT(publisher(call, body))
                            .build();
            case JOB_KEY ->
                    request.setHeader("Content-Type", JobAnswer.JSON)
                            .POST(publisher(call, body))
                            .build();
            case JOB_RESULT ->
                    request.setHeader("Content-Type", JobAnswer.BYTES)
                            .POST(publisher(call, body))
                            .build();
            case AI -> throw new IllegalArgumentException("Not a job route");
        };
    }

    /** The client reads the next piece only when the last one is sent. */
    private static BodyPublisher publisher(JobCall call, InputStream body) throws IOException {
        if (call.length() > 0) {
            return BodyPublishers.fromPublisher(
                    BodyPublishers.ofInputStream(() -> body), call.length());
        }
        // Reading to the end stops the clock for the arrival of the request.
        if (body.read() != -1) {
            throw new IOException("A body without a length");
        }
        return BodyPublishers.noBody();
    }

    /** Empty if there is no answer: no connection, a wrong certificate, or a broken call. */
    private Optional<HttpResponse<InputStream>> send(HttpRequest request)
            throws InterruptedIOException {
        try {
            return Optional.of(client.send(request, BodyHandlers.ofInputStream()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Only these certificates, not the ones of the Java runtime. The client checks the name. */
    private static SSLContext trustOnly(List<Certificate> ca) throws StartRefusedException {
        try {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(null, null);
            for (int i = 0; i < ca.size(); i++) {
                store.setCertificateEntry("ca-" + i, ca.get(i));
            }
            TrustManagerFactory trust =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(store);
            // The newest version that it offers. It also permits TLS 1.2, the minimum.
            SSLContext context = SSLContext.getInstance("TLSv1.3");
            context.init(null, trust.getTrustManagers(), null);
            return context;
        } catch (IOException | GeneralSecurityException e) {
            throw new StartRefusedException(StartValues.JOB_CA);
        }
    }
}
