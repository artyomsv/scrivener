package docvault.gateway;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Makes a new answer for the sandbox from the answer of the service (docs/spec/04, section 19.2).
 * No header list and no error body is copied, so nothing in them reaches the sandbox by accident.
 */
final class JobAnswer {

    static final String JSON = "application/json";
    static final String BYTES = "application/octet-stream";

    /** Of the answers with a body (docs/spec/04, section 19.1). */
    static final long MAX_KEY_BYTES = 6L * 1024 * 1024;

    static final long MAX_INPUT_BYTES = 60_000_000;

    private static final String UNKNOWN = "internal_error";
    private static final int MAX_PROBLEM_BYTES = 64 * 1024;
    private static final Pattern CODE = Pattern.compile("[a-z_]{1,64}");
    private static final Pattern LENGTH = Pattern.compile("[0-9]{1,18}");
    private static final Pattern SECONDS = Pattern.compile("[0-9]{1,5}");
    private static final JsonFactory READER = new JsonFactory();

    private JobAnswer() {}

    static void pass(
            Route route, HttpResponse<?> answer, InputStream content, HttpExchange exchange)
            throws IOException {
        int status = answer.statusCode();
        if (status >= 400 && status <= 599) {
            Replies.problem(exchange, status, code(content), retryAfter(answer));
            return;
        }
        switch (route) {
            case JOB_KEY -> passBody(answer, content, exchange, JSON, MAX_KEY_BYTES);
            case JOB_INPUT -> passBody(answer, content, exchange, BYTES, MAX_INPUT_BYTES);
            case JOB_OUTPUT, JOB_RESULT -> {
                if (status == 204) {
                    exchange.sendResponseHeaders(204, -1);
                } else {
                    Replies.unavailable(exchange);
                }
            }
            case AI -> throw new IllegalArgumentException("Not a job route");
        }
    }

    /** The client never gives more bytes than the length. It fails if there are fewer. */
    private static void passBody(
            HttpResponse<?> answer,
            InputStream content,
            HttpExchange exchange,
            String type,
            long limit)
            throws IOException {
        long length = header(answer, "Content-Length", LENGTH).map(Long::parseLong).orElse(-1L);
        if (answer.statusCode() != 200 || length < 0 || length > limit) {
            Replies.unavailable(exchange);
            return;
        }
        exchange.getResponseHeaders().set("Content-Type", type);
        // For the JDK server, 0 is an unknown length and -1 is no body.
        exchange.sendResponseHeaders(200, length == 0 ? -1 : length);
        if (length > 0) {
            OutputStream out = exchange.getResponseBody();
            content.transferTo(out);
            out.flush();
        }
    }

    /** Only a number of seconds. A date is thrown away. */
    static Optional<String> retryAfter(HttpResponse<?> answer) {
        return header(answer, "Retry-After", SECONDS);
    }

    private static Optional<String> header(HttpResponse<?> answer, String name, Pattern permitted) {
        return answer.headers()
                .firstValue(name)
                .filter(value -> permitted.matcher(value).matches());
    }

    /** The code of an error answer (docs/spec/README, section 11.1). All else is thrown away. */
    private static String code(InputStream content) {
        try (JsonParser json = READER.createParser(content.readNBytes(MAX_PROBLEM_BYTES))) {
            if (json.nextToken() != JsonToken.START_OBJECT) {
                return UNKNOWN;
            }
            while (json.nextToken() == JsonToken.FIELD_NAME) {
                String name = json.currentName();
                JsonToken value = json.nextToken();
                if (name.equals("code") && value == JsonToken.VALUE_STRING) {
                    String code = json.getText();
                    return CODE.matcher(code).matches() ? code : UNKNOWN;
                }
                json.skipChildren();
            }
        } catch (IOException e) {
            // No JSON, or a broken connection. The status is still right.
        }
        return UNKNOWN;
    }
}
