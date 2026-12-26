package docvault.service.log;

import io.vertx.core.json.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** The lines that SafeLog writes while something runs. */
public final class LogLines {

    private static final Duration MOST = Duration.ofSeconds(20);

    /** The IDs of the requests that got an answer since the start of the last search. */
    private static final Set<String> ANSWERED = ConcurrentHashMap.newKeySet();

    /** Wakes up who waits for a line. Each method uses the same lock. */
    private static final class Written extends ByteArrayOutputStream {
        @Override
        public synchronized void write(byte[] text, int start, int length) {
            super.write(text, start, length);
            notifyAll();
        }

        /** Without the start of a line that another thread still writes. */
        private synchronized List<JsonObject> wholeLines() {
            String text = toString(StandardCharsets.UTF_8);
            return parsed(text.substring(0, text.lastIndexOf('\n') + 1));
        }

        private synchronized List<JsonObject> waitForTheEndOf(Set<String> requests, Duration most) {
            long end = System.nanoTime() + most.toNanos();
            List<JsonObject> lines = wholeLines();
            Set<String> open = withoutEnd(requests, lines);
            while (!open.isEmpty()) {
                long left = Duration.ofNanos(end - System.nanoTime()).toMillis();
                if (left <= 0) {
                    throw new AssertionError(
                            "%d of %d requests have no line request_ended after %s"
                                    .formatted(open.size(), requests.size(), most));
                }
                try {
                    wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                lines = wholeLines();
                open = withoutEnd(requests, lines);
            }
            return lines;
        }
    }

    private LogLines() {}

    /** For an action that sends no request. Else the last line of a request can be missing. */
    public static List<JsonObject> of(Runnable action) {
        PrintStream original = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ANSWERED.clear();
        System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        try {
            action.run();
        } finally {
            System.setOut(original);
        }
        if (!ANSWERED.isEmpty()) {
            throw new AssertionError("The action sent a request, so use LogLines.ofRequests");
        }
        return parsed(bytes.toString(StandardCharsets.UTF_8));
    }

    /**
     * For an action that sends one or more requests. The service writes the last line of a request
     * after its answer, so this waits for that line of each request. An action without a request is
     * a fault: then "no secret is in the log" would say nothing.
     */
    public static List<JsonObject> ofRequests(Runnable action) {
        return ofRequests(action, MOST);
    }

    static List<JsonObject> ofRequests(Runnable action, Duration most) {
        PrintStream original = System.out;
        Written written = new Written();
        ANSWERED.clear();
        System.setOut(new PrintStream(written, true, StandardCharsets.UTF_8));
        try {
            action.run();
            Set<String> requests = Set.copyOf(ANSWERED);
            if (requests.isEmpty()) {
                throw new AssertionError("The action sent no request with a client of the tests");
            }
            return written.waitForTheEndOf(requests, most);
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
        ANSWERED.add(requestId);
    }

    private static Set<String> withoutEnd(Set<String> requests, List<JsonObject> lines) {
        Set<String> ended =
                lines.stream()
                        .filter(line ->
                                LogEvent.REQUEST_ENDED.code().equals(line.getString("event")))
                        .map(line -> line.getString("requestId"))
                        .collect(Collectors.toSet());
        return requests.stream().filter(id -> !ended.contains(id)).collect(Collectors.toSet());
    }

    private static List<JsonObject> parsed(String text) {
        return text.lines().map(JsonObject::new).toList();
    }
}
