package docvault.gateway;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/main/java/dev/codespire/modelproxy/Replies.java, licence FSL-1.1-ALv2.
/** The answers that the gateway makes itself (docs/spec/README, section 11). */
final class Replies {

    private Replies() {}

    static void routeRefused(HttpExchange exchange) throws IOException {
        problem(exchange, 404, "route_refused", Optional.empty());
    }

    static void malformedRequest(HttpExchange exchange) throws IOException {
        problem(exchange, 400, "malformed_request", Optional.empty());
    }

    static void tooLarge(HttpExchange exchange) throws IOException {
        problem(exchange, 413, "file_too_large", Optional.empty());
    }

    static void aiRequestTooLarge(HttpExchange exchange) throws IOException {
        problem(exchange, 413, "ai_request_too_large", Optional.empty());
    }

    static void aiFieldRefused(HttpExchange exchange) throws IOException {
        problem(exchange, 422, "ai_field_refused", Optional.empty());
    }

    static void aiModelRefused(HttpExchange exchange) throws IOException {
        problem(exchange, 422, "ai_model_refused", Optional.empty());
    }

    static void unavailable(HttpExchange exchange) throws IOException {
        problem(exchange, 503, "service_unavailable", Optional.of("1"));
    }

    static void problem(HttpExchange exchange, int status, String code, Optional<String> retryAfter)
            throws IOException {
        retryAfter.ifPresent(value -> exchange.getResponseHeaders().set("Retry-After", value));
        String text =
                "{\"type\":\"about:blank\",\"status\":" + status + ",\"code\":\"" + code + "\"}";
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/problem+json");
        if (exchange.getRequestMethod().equals("HEAD")) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, body.length);
        // Sent now: the close of the exchange can wait for the rest of the request.
        OutputStream out = exchange.getResponseBody();
        out.write(body);
        out.flush();
    }
}
