package docvault.gateway;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import docvault.job.contract.JobLimits;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * All that the gateway takes over from a job call of the sandbox (docs/spec/04, section 19.2). Each
 * other header is forgotten here.
 *
 * @param target the path, which passed the route check
 * @param length of the body. The JDK server never gives more bytes than this
 * @param headers for the service, all with a checked value
 */
record JobCall(Route route, String target, long length, Map<String, String> headers) {

    static final String END = "X-Docvault-End";
    static final String OUTPUTS = "X-Docvault-Outputs";
    static final String POD_TOKEN = "X-Docvault-Pod-Token";

    private static final int MAX_KEY_BYTES = 4 * 1024;
    private static final String LENGTH = "Content-Length";
    private static final Pattern LENGTH_VALUE = Pattern.compile("[0-9]{1,18}");

    /** Empty if a header has a wrong value or comes twice, or if the length is not known. */
    static Optional<JobCall> read(Route route, HttpExchange exchange) {
        Headers given = exchange.getRequestHeaders();
        if (given.containsKey("Transfer-Encoding")) {
            return Optional.empty();
        }
        Map<String, Pattern> permitted = new HashMap<>(headersOf(route));
        permitted.put(LENGTH, LENGTH_VALUE);
        Map<String, String> taken = new HashMap<>();
        for (Map.Entry<String, Pattern> header : permitted.entrySet()) {
            List<String> values = given.getOrDefault(header.getKey(), List.of());
            if (values.isEmpty()) {
                continue;
            }
            if (values.size() > 1 || !header.getValue().matcher(values.getFirst()).matches()) {
                return Optional.empty();
            }
            taken.put(header.getKey(), values.getFirst());
        }
        String length = taken.remove(LENGTH);
        return Optional.of(
                new JobCall(
                        route,
                        exchange.getRequestURI().toString(),
                        length == null ? 0 : Long.parseLong(length),
                        Map.copyOf(taken)));
    }

    private static Map<String, Pattern> headersOf(Route route) {
        return switch (route) {
            case JOB_KEY -> Map.of(POD_TOKEN, Pattern.compile("[A-Za-z0-9._~+/=-]+"));
            case JOB_RESULT ->
                    Map.of(
                            END, Pattern.compile("[a-z_]{1,64}"),
                            OUTPUTS, Pattern.compile("[0-9]{1,2}"));
            case JOB_INPUT, JOB_OUTPUT -> Map.of();
            case AI -> throw new IllegalArgumentException("Not a job route");
        };
    }

    /** Whether the body is in its limit. An output is also counted. */
    boolean fits(OutputBudget outputs) {
        return switch (route) {
            case JOB_KEY -> length <= MAX_KEY_BYTES;
            case JOB_INPUT -> length == 0;
            case JOB_OUTPUT -> outputs.take(number(), length);
            case JOB_RESULT -> length <= JobLimits.MAX_RESULT_BODY_BYTES;
            case AI -> false;
        };
    }

    private int number() {
        return Integer.parseInt(target.substring(target.lastIndexOf('/') + 1));
    }
}
