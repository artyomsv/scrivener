package docvault.service.job;

import docvault.service.web.ErrorCode;

/** Who may call a path of the internal port, and the answer to all others. */
enum Caller {
    /** With a token of Keycloak. */
    RUNNER(ErrorCode.LOGIN_REQUIRED),

    /** With the token of its job. Its gateway adds the token. */
    SANDBOX(ErrorCode.JOB_TOKEN_INVALID);

    private final ErrorCode refusal;

    Caller(ErrorCode refusal) {
        this.refusal = refusal;
    }

    ErrorCode refusal() {
        return refusal;
    }
}
