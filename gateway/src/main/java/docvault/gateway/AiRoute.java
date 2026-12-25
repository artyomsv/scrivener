package docvault.gateway;

import com.sun.net.httpserver.HttpExchange;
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
        // The bytes are free again before the long call to the provider.
        Optional<AiRequest> request = read(exchange, body);
        if (request.isPresent()) {
            provider.call(request.get(), exchange);
        }
    }

    /** Empty if the request is refused. Then the answer is already sent. */
    private Optional<AiRequest> read(HttpExchange exchange, InputStream body) throws IOException {
        byte[] text = body.readNBytes(JobLimits.MAX_AI_REQUEST_BYTES + 1);
        if (text.length > JobLimits.MAX_AI_REQUEST_BYTES) {
            Replies.aiRequestTooLarge(exchange);
            return Optional.empty();
        }
        try {
            return Optional.of(AiRequestReader.read(text, job));
        } catch (AiRefusedException refused) {
            switch (refused.reason()) {
                case FIELD -> Replies.aiFieldRefused(exchange);
                case MODEL -> Replies.aiModelRefused(exchange);
            }
            return Optional.empty();
        }
    }
}
