package docvault.gateway;

import java.io.PrintStream;
import java.time.Duration;
import java.util.Optional;

// Copied from artyomsv/code-spire, commit 992eb3a85c14779ce81e61636064776f7db4d022, and changed:
// spire-model-proxy/src/main/java/dev/codespire/modelproxy/RequestLine.java, FSL-1.1-ALv2.
/**
 * The only way to the output (docs/spec/04, section 19.6). No method takes a text of a request, so
 * no header, body, query or path can come into a line.
 */
final class GatewayLog {

    /** The status when the connection broke before the answer was complete. */
    static final int NO_ANSWER = 0;

    private final PrintStream out;

    GatewayLog(PrintStream out) {
        this.out = out;
    }

    static GatewayLog standardOutput() {
        return new GatewayLog(System.out);
    }

    void request(Optional<Route> route, int status, Duration time) {
        String name = route.map(Route::code).orElse("none");
        write("gw route=" + name + " status=" + status + " ms=" + time.toMillis());
    }

    void report(AiCounters counters) {
        write(
                "gw report calls="
                        + counters.calls()
                        + " in="
                        + counters.inputTokens()
                        + " out="
                        + counters.outputTokens()
                        + " refused="
                        + counters.refused()
                        + " complete="
                        + counters.complete());
    }

    void listening() {
        write("gw listening");
    }

    /** The name of a start value comes from the environment, so only a plain one is written. */
    void startRefused(String value) {
        write("gw start_refused value=" + (value.matches("\\w{1,64}") ? value : "unknown"));
    }

    void fault() {
        write("gw fault");
    }

    private void write(String line) {
        out.println(line);
        out.flush();
    }
}
