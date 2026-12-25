package docvault.gateway;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The permitted routes (docs/spec/04, section 19.1). A request is compared as raw text, before any
 * decoding, so nobody can read it in another way than this check. AI exists only in a unit B.
 */
enum Route {
    JOB_KEY("POST", "/job/v1/key"),
    JOB_INPUT("GET", "/job/v1/inputs/(?:0|[1-9][0-9]{0,2})"),
    JOB_OUTPUT("PUT", "/job/v1/outputs/(?:0|[1-9][0-9]{0,2})"),
    JOB_RESULT("POST", "/job/v1/result"),
    AI("POST", "/ai/v1/chat/completions");

    private final String method;
    private final Pattern target;

    Route(String method, String target) {
        this.method = method;
        this.target = Pattern.compile(target);
    }

    /**
     * The target is the text of the request line: a path, and all that a caller wrote around it.
     */
    static Optional<Route> of(String method, String target) {
        return Arrays.stream(values())
                .filter(route -> route.method.equals(method))
                .filter(route -> route.target.matcher(target).matches())
                .findFirst();
    }

    /** Files need more time than the short bodies of the other routes. */
    boolean carriesFile() {
        return this == JOB_INPUT || this == JOB_OUTPUT;
    }

    String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
