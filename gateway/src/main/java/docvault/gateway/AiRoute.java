package docvault.gateway;

import com.sun.net.httpserver.HttpExchange;
import docvault.gateway.AiRefusedException.Reason;
import docvault.job.contract.JobLimits;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * The AI route of unit B (docs/spec/04, sections 19.1 and 19.3). It gives only a typed request on,
 * never bytes of the sandbox. A unit A has no object of this class.
 */
final class AiRoute implements Target {

    /** Calls the AI provider and answers the exchange. */
    @FunctionalInterface
    interface Provider {
        void call(AiRequest request, HttpExchange exchange) throws IOException;
    }

    private final AiJob job;
    private final Provider provider;

    AiRoute(AiJob job, Provider provider) {
        this.job = job;
        this.provider = provider;
    }

    @Override
    public void handle(Route route, HttpExchange exchange, InputStream body) throws IOException {
        Optional<AiRequest> request = read(exchange, body);
        if (request.isPresent()) {
            provider.call(request.get(), exchange);
        }
    }

    /** Empty if the request is refused. Then the answer is already sent. */
    private Optional<AiRequest> read(HttpExchange exchange, InputStream body) throws IOException {
        SizedBody sized = new SizedBody(body, JobLimits.MAX_AI_REQUEST_BYTES);
        Optional<AiRequest> request = Optional.empty();
        Optional<Reason> refused = Optional.empty();
        try {
            request = Optional.of(AiRequestReader.read(sized, job));
        } catch (AiRefusedException e) {
            refused = Optional.of(e.reason());
        }
        sized.readRest();
        // The size decides first, also when the part before the limit has another fault.
        if (sized.isTooLarge()) {
            Replies.aiRequestTooLarge(exchange);
            return Optional.empty();
        }
        if (refused.isPresent()) {
            switch (refused.get()) {
                case FIELD -> Replies.aiFieldRefused(exchange);
                case MODEL -> Replies.aiModelRefused(exchange);
            }
        }
        return request;
    }
}
