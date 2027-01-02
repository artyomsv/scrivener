package docvault.service.web;

import java.util.regex.Pattern;

/**
 * The templates of all paths, for the log. A line names only a constant of this list, so no part of
 * a real path can come into the log. RouteTest compares the paths under /api with the resources.
 * The others exist only on the internal port, and docvault.service.job gives them their rules.
 */
public enum Route {
    AUTH_LOGIN("/api/auth/login"),
    AUTH_CALLBACK("/api/auth/callback"),
    AUTH_LOGOUT("/api/auth/logout"),
    ME("/api/me"),
    ACCOUNT("/api/account"),
    ACCOUNT_DELETION("/api/account/deletion"),
    PUBLIC_CONFIG("/api/public-config"),
    AI_PROVIDERS("/api/ai/providers"),
    CHANGES("/api/changes"),
    VAULT("/api/vault"),
    VAULT_LOCK("/api/vault/lock"),
    VAULT_ACTIVITY("/api/vault/activity"),
    VAULT_SESSIONS("/api/vault/sessions"),
    VAULT_SESSION("/api/vault/sessions/{sessionId}"),
    VAULT_CHECKS("/api/vault/checks"),
    VAULT_METHODS("/api/vault/methods"),
    VAULT_METHOD("/api/vault/methods/{methodId}"),
    VAULT_UNLOCK_KEY("/api/vault/checks/{checkId}/unlock-key"),

    PERIODS("/api/periods"),
    PERIOD("/api/periods/{periodId}"),
    UPLOADS("/api/uploads"),
    UPLOAD("/api/uploads/{uploadId}"),
    UPLOAD_CONTENT("/api/uploads/{uploadId}/content"),

    /** Before the next one, because its path has the form of an ID too. */
    DOCUMENT_QUERY("/api/documents/query"),
    DOCUMENT("/api/documents/{documentId}"),
    DOCUMENT_CONTENT("/api/documents/{documentId}/content"),
    EXPORTS("/api/exports"),
    EXPORT("/api/exports/{exportId}"),
    EXPORT_PART("/api/exports/{exportId}/parts/{part}"),
    PERIOD_FILING("/api/periods/{periodId}/filing"),
    FILING("/api/filings/{filingId}"),
    INTERNAL_CLAIM("/internal/jobs/claim"),
    INTERNAL_HEARTBEAT("/internal/jobs/{jobId}/attempts/{attempt}/heartbeat"),
    INTERNAL_END("/internal/jobs/{jobId}/attempts/{attempt}/end"),
    INTERNAL_RUNNER("/internal/runners/heartbeat"),
    JOB_KEY("/job/v1/key"),
    JOB_INPUT("/job/v1/inputs/{number}"),
    JOB_OUTPUT("/job/v1/outputs/{number}"),
    JOB_RESULT("/job/v1/result"),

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
