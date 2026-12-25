package docvault.service.job;

import docvault.job.contract.JobLimits;
import docvault.service.web.Route;
import io.vertx.core.http.HttpMethod;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The eight routes of the internal port and their rules (docs/spec/04, sections 6 to 8). Another
 * path does not exist there.
 */
enum InternalRoute {
    CLAIM(Route.INTERNAL_CLAIM, HttpMethod.POST, Caller.RUNNER, Limits.JSON),
    HEARTBEAT(Route.INTERNAL_HEARTBEAT, HttpMethod.POST, Caller.RUNNER, Limits.JSON),
    END(Route.INTERNAL_END, HttpMethod.POST, Caller.RUNNER, Limits.JSON),
    RUNNER_HEARTBEAT(Route.INTERNAL_RUNNER, HttpMethod.POST, Caller.RUNNER, Limits.JSON),
    KEY(Route.JOB_KEY, HttpMethod.POST, Caller.SANDBOX, Limits.KEY),
    INPUT(Route.JOB_INPUT, HttpMethod.GET, Caller.SANDBOX, 0),
    OUTPUT(Route.JOB_OUTPUT, HttpMethod.PUT, Caller.SANDBOX, JobLimits.MAX_RESULT_BYTES),
    RESULT(Route.JOB_RESULT, HttpMethod.POST, Caller.SANDBOX, JobLimits.MAX_RESULT_BODY_BYTES);

    /** Bytes of a JSON body (docs/spec/03, section 15). */
    private static final class Limits {
        private static final long JSON = 64 * 1024;
        private static final long KEY = 4 * 1024;
    }

    /** A path that fits. The ID is empty when the template has none. */
    record Match(InternalRoute route, Optional<UUID> jobId) {}

    private final HttpMethod method;
    private final Caller caller;
    private final long maxBytes;
    private final boolean namesJob;
    private final Pattern path;

    InternalRoute(Route template, HttpMethod method, Caller caller, long maxBytes) {
        this.method = method;
        this.caller = caller;
        this.maxBytes = maxBytes;
        this.namesJob = template.toString().contains("{jobId}");
        this.path = patternOf(template.toString());
    }

    HttpMethod method() {
        return method;
    }

    Caller caller() {
        return caller;
    }

    /** The largest body. */
    long maxBytes() {
        return maxBytes;
    }

    /**
     * Compares the path as it came, before any decoding, so nobody can read it in another way than
     * this check.
     */
    static Optional<Match> of(String path) {
        for (InternalRoute route : values()) {
            Matcher found = route.path.matcher(path);
            if (found.matches()) {
                return Optional.of(
                        new Match(
                                route,
                                route.namesJob
                                        ? Optional.of(UUID.fromString(found.group("jobId")))
                                        : Optional.empty()));
            }
        }
        return Optional.empty();
    }

    /** The templates hold only letters, digits, "/" and the three names. */
    private static Pattern patternOf(String template) {
        return Pattern.compile(
                template.replace(
                                "{jobId}",
                                "(?<jobId>[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})")
                        .replace("{attempt}", "[1-9][0-9]{0,8}")
                        .replace("{number}", "(?:0|[1-9][0-9]{0,2})"));
    }
}
