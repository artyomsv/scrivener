package docvault.gateway;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/main/java/dev/codespire/modelproxy/Replies.java, licence FSL-1.1-ALv2.
/** The answers that the gateway makes itself (docs/spec/README, section 11). */
final class Replies {

    private Replies() {}

    static void routeRefused(HttpExchange exchange) throws IOException {
        problem(exchange, 404, "route_refused");
    }

    static void unavailable(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Retry-After", "1");
        problem(exchange, 503, "service_unavailable");
    }

    private static void problem(HttpExchange exchange, int status, String code) throws IOException {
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
