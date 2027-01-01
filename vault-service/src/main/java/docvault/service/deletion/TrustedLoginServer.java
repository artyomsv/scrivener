package docvault.service.deletion;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;

/**
 * Asks Keycloak over TLS. It follows no redirect and uses no proxy, because both could give the
 * secret or the token to somebody else.
 */
final class TrustedLoginServer implements LoginServer {

    /** For one whole question, with the connection and the body. */
    private static final Duration LIMIT = Duration.ofSeconds(10);

    /** A token has about 1 KB. */
    private static final int LARGEST_ANSWER = 64 * 1024;

    private final SSLContext trust;
    private final Duration limit;

    TrustedLoginServer(SSLContext trust) {
        this(trust, LIMIT);
    }

    TrustedLoginServer(SSLContext trust, Duration limit) {
        this.trust = trust;
        this.limit = limit;
    }

    Duration limit() {
        return limit;
    }

    /** Each question has an own connection. A kept one could be closed at the other end. */
    @Override
    public Answer send(HttpRequest request) {
        HttpClient client =
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .proxy(HttpClient.Builder.NO_PROXY)
                        .sslContext(trust)
                        .build();
        try {
            HttpResponse<String> answer =
                    answerOf(
                            client.sendAsync(
                                    request,
                                    BodyHandlers.limiting(
                                            BodyHandlers.ofString(), LARGEST_ANSWER)));
            return new Answer(answer.statusCode(), answer.body());
        } finally {
            client.shutdownNow();
        }
    }

    private HttpResponse<String> answerOf(CompletableFuture<HttpResponse<String>> answer) {
        try {
            return answer.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException _) {
            throw new LoginDeletionException(LoginDeletionFault.UNREACHABLE);
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
            throw new LoginDeletionException(LoginDeletionFault.UNREACHABLE);
        } catch (ExecutionException e) {
            throw new LoginDeletionException(nameOf(e.getCause()));
        }
    }

    /** The fault of TLS is an IOException too, so it comes first. */
    private static LoginDeletionFault nameOf(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SSLException) {
                return LoginDeletionFault.TLS;
            }
        }
        return failure instanceof IOException
                ? LoginDeletionFault.UNREACHABLE
                : LoginDeletionFault.OTHER;
    }
}
