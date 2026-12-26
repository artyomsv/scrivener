package docvault.service.account;

import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import docvault.service.web.SteadyClock;
import io.quarkus.tls.TlsConfigurationRegistry;
import io.quarkus.tls.runtime.config.TlsConfigUtils;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Context;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.RequestOptions;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Does Keycloak answer (docs/spec/01, section 12)? Quarkus does not ask before it sends a browser
 * there. The memory of the last fault is for all people, so no address and no cookie holds a
 * reason, and no other site can make one up.
 */
@Singleton
class LoginService {

    /** The name in application.yml. It trusts only the CA of Keycloak. */
    private static final String TRUST = "login";

    /** The document that Quarkus needs too. Something else at this address does not have it. */
    private static final String DOCUMENT = "/.well-known/openid-configuration";

    /** So long a person waits when nobody answers. */
    private static final Duration LIMIT = Duration.ofSeconds(2);

    /**
     * So long a fault counts without a new question. The welcome page asks up to three times in
     * three seconds, so it always shows the reason, also after a short fault.
     */
    private static final Duration PAUSE = Duration.ofSeconds(5);

    private static final int OKAY = 200;

    private final Vertx vertx;
    private final SteadyClock clock;
    private final HttpClient client;
    private final RequestOptions request;

    /** Anybody can cause a question. If each had its own, many of them would look like a fault. */
    private final SharedQuestion<Boolean> question = new SharedQuestion<>(this::ask);

    /** When Keycloak last gave no answer, by the clock. Empty when it has answered since. */
    private final AtomicReference<Optional<Long>> fault = new AtomicReference<>(Optional.empty());

    @Inject
    LoginService(
            Vertx vertx,
            SteadyClock clock,
            TlsConfigurationRegistry certificates,
            LoginConfig config) {
        this.vertx = vertx;
        this.clock = clock;
        HttpClientOptions options = new HttpClientOptions();
        TlsConfigUtils.configure(options, certificates.get(TRUST).orElseThrow());
        // A kept connection could be closed at the other end, and that would look like a fault.
        this.client =
                vertx.createHttpClient(
                        options.setKeepAlive(false)
                                .setConnectTimeout((int) LIMIT.toMillis())
                                .setSslHandshakeTimeout(LIMIT.toMillis())
                                .setSslHandshakeTimeoutUnit(TimeUnit.MILLISECONDS));
        this.request =
                new RequestOptions()
                        .setAbsoluteURI(config.url() + DOCUMENT)
                        .setTimeout(LIMIT.toMillis());
    }

    void hasAnswered() {
        fault.set(Optional.empty());
    }

    Refusal gaveNoAnswer() {
        fault.set(Optional.of(clock.nanoTime()));
        return new Refusal(ErrorCode.LOGIN_SERVICE_UNAVAILABLE);
    }

    /** For somebody who needs Keycloak now. It asks. */
    Uni<Boolean> isAway() {
        if (fault.get().filter(this::isFresh).isPresent()) {
            return Uni.createFrom().item(true);
        }
        // The answer can come on the thread of another request, and each request keeps its own.
        Context caller = vertx.getOrCreateContext();
        return Uni.createFrom()
                .completionStage(() -> question.ask().toCompletionStage())
                .emitOn(step -> caller.runOnContext(_ -> step.run()));
    }

    /**
     * For somebody who only wants to know if a login works again. Without a fault it asks nobody.
     */
    Uni<Boolean> isStillAway() {
        return fault.get().isEmpty() ? Uni.createFrom().item(false) : isAway();
    }

    private Future<Boolean> ask() {
        return client.request(request)
                .compose(HttpClientRequest::send)
                .compose(answer -> answer.body().map(answer.statusCode() == OKAY))
                .timeout(LIMIT.toMillis(), TimeUnit.MILLISECONDS)
                .otherwise(false)
                .map(this::remember);
    }

    private boolean remember(boolean isThere) {
        if (isThere) {
            hasAnswered();
        } else {
            gaveNoAnswer();
        }
        return !isThere;
    }

    private boolean isFresh(long since) {
        return clock.nanoTime() - since < PAUSE.toNanos();
    }
}
