package docvault.service.log;

import io.vertx.core.json.JsonObject;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Keeps what the service writes and knows which requests got an answer. The service writes the last
 * line of a request after its answer, so a test has to wait for that line before it reads the text.
 */
public final class HeldLog extends ByteArrayOutputStream {

    static final Duration MOST = Duration.ofSeconds(20);

    /** The IDs of the requests that got an answer since the start of the last search. */
    private static final Set<String> ANSWERED = ConcurrentHashMap.newKeySet();

    private HeldLog() {}

    /** Only one search runs at a time, because each of them takes the output of the process. */
    public static HeldLog start() {
        ANSWERED.clear();
        return new HeldLog();
    }

    static void answered(String requestId) {
        ANSWERED.add(requestId);
    }

    static boolean hasRequests() {
        return !ANSWERED.isEmpty();
    }

    /** Wakes up who waits for a line. Each method uses the same lock. */
    @Override
    public synchronized void write(byte[] text, int start, int length) {
        super.write(text, start, length);
        notifyAll();
    }

    /**
     * The text with the last line of each request. No request is a fault: then "no secret is in the
     * log" would say nothing. No message shows the text, because it can hold a secret.
     */
    public String afterTheRequests() {
        return afterTheRequests(MOST);
    }

    synchronized String afterTheRequests(Duration most) {
        Set<String> requests = Set.copyOf(ANSWERED);
        if (requests.isEmpty()) {
            throw new AssertionError("The action sent no request with a client of the tests");
        }
        long end = System.nanoTime() + most.toNanos();
        Set<String> open = withoutEnd(requests);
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
            open = withoutEnd(requests);
        }
        return wholeLines();
    }

    /** Without the start of a line that another thread still writes. */
    private String wholeLines() {
        String text = toString(StandardCharsets.UTF_8);
        return text.substring(0, text.lastIndexOf('\n') + 1);
    }

    /** A test and a library can also write lines that are not JSON. */
    private Set<String> withoutEnd(Set<String> requests) {
        String event = "\"event\":\"" + LogEvent.REQUEST_ENDED.code() + "\"";
        Set<String> ended =
                wholeLines()
                        .lines()
                        .filter(line -> line.startsWith("{") && line.contains(event))
                        .map(line -> new JsonObject(line).getString("requestId"))
                        .collect(Collectors.toSet());
        return requests.stream().filter(id -> !ended.contains(id)).collect(Collectors.toSet());
    }
}
