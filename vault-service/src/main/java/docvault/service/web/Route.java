package docvault.service.web;

import java.util.regex.Pattern;

/**
 * The templates of all paths under /api, for the log. A line names only a constant of this list, so
 * no part of a real path can come into the log. RouteTest compares the list with the resources.
 */
enum Route {
    AUTH_LOGIN("/api/auth/login"),
    AUTH_CALLBACK("/api/auth/callback"),
    AUTH_LOGOUT("/api/auth/logout"),
    ME("/api/me"),
    PUBLIC_CONFIG("/api/public-config"),

    /** Each path without a template. */
    NONE("none");

    private final String template;
    private final Pattern pattern;

    Route(String template) {
        this.template = template;
        this.pattern = patternOf(template);
    }

    /** The path as it came. A path with an encoded character has no template. */
    static Route of(String path) {
        if (path != null) {
            for (Route route : values()) {
                if (route.pattern.matcher(path).matches()) {
                    return route;
                }
            }
        }
        return NONE;
    }

    /** "/api/test/{testId}" stands for each path with one more part after "/api/test/". */
    static Pattern patternOf(String template) {
        String quoted = "\\Q" + template.replaceAll("\\{[A-Za-z]+}", "\\\\E[^/]+\\\\Q") + "\\E";
        return Pattern.compile(quoted);
    }

    @Override
    public String toString() {
        return template;
    }
}
