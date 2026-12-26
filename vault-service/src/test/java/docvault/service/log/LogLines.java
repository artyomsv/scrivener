package docvault.service.log;

import io.vertx.core.json.JsonObject;
import java.io.PrintStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/** The lines that SafeLog writes while something runs. */
public final class LogLines {

    private LogLines() {}

    /** For an action that sends no request. Else the last line of a request can be missing. */
    public static List<JsonObject> of(Runnable action) {
        PrintStream original = System.out;
        HeldLog held = HeldLog.start();
        System.setOut(new PrintStream(held, true, StandardCharsets.UTF_8));
        try {
            action.run();
        } finally {
            System.setOut(original);
        }
        if (HeldLog.hasRequests()) {
            throw new AssertionError("The action sent a request, so use LogLines.ofRequests");
        }
        return parsed(held.toString(StandardCharsets.UTF_8));
    }

    /**
     * For an action that sends one or more requests. The service writes the last line of a request
     * after its answer, so this waits for that line of each request. An action without a request is
     * a fault: then "no secret is in the log" would say nothing.
     */
    public static List<JsonObject> ofRequests(Runnable action) {
        return ofRequests(action, HeldLog.MOST);
    }

    static List<JsonObject> ofRequests(Runnable action, Duration most) {
        PrintStream original = System.out;
        HeldLog held = HeldLog.start();
        System.setOut(new PrintStream(held, true, StandardCharsets.UTF_8));
        try {
            action.run();
            return parsed(held.afterTheRequests(most));
        } finally {
            System.setOut(original);
        }
    }

    /** Each client of the tests calls it with each answer. */
    public static <T> HttpResponse<T> answered(HttpResponse<T> response) {
        answered(response.headers().firstValue("X-Request-Id").orElse("an answer without an ID"));
        return response;
    }

    static void answered(String requestId) {
        HeldLog.answered(requestId);
    }

    private static List<JsonObject> parsed(String text) {
        return text.lines().map(JsonObject::new).toList();
    }
}
