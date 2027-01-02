package docvault.service.web;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/** All codes of this service with their status (docs/spec/README.md, sections 11.2 and 11.3). */
public enum ErrorCode {
    MALFORMED_REQUEST(400),
    INVALID_FIELD(400),
    LOGIN_REQUIRED(401),
    ROLE_MISSING(403),
    ORIGIN_REFUSED(403),
    FRESH_CHECK_REQUIRED(403),
    FRESH_LOGIN_REQUIRED(403),
    CONSENT_REQUIRED(403),
    NOT_FOUND(404),
    METHOD_NOT_ALLOWED(405),
    VERSION_CONFLICT(409),
    STATE_CONFLICT(409),
    IDEMPOTENCY_CONFLICT(409),
    OTHER_LOGIN(409),
    VAULT_EXISTS(409),
    VAULT_SETUP_INCOMPLETE(409),
    METHOD_LIST_DAMAGED(409),
    KEY_CHANGE_RUNNING(409),
    KEY_CHANGE_STOPPED(409),
    OLD_KEY_MISSING(409),
    VAULT_CONTENT_DAMAGED(409),
    USED_IN_FROZEN_RETURN(409),
    VALUES_NOT_CHECKED(409),
    CONSENT_OUTDATED(409),
    ACCOUNT_CLOSING(409),
    CHECK_EXPIRED(410),
    FILE_TOO_LARGE(413),
    MEDIA_TYPE_REFUSED(415),
    UNLOCK_FAILED(422),
    METHOD_TEST_FAILED(422),
    FILE_TYPE_REFUSED(422),
    SIZE_MISMATCH(422),
    TOO_MANY_FILES(422),
    VAULT_FULL(422),
    TOO_MANY_DOCUMENTS(422),
    YEAR_NOT_SUPPORTED(422),
    VAULT_LOCKED(423),
    TOO_MANY_REQUESTS(429, Duration.ofSeconds(1)),
    AI_LIMIT_REACHED(429, Duration.ofHours(1)),
    INTERNAL_ERROR(500),
    VAULT_CAPACITY_REACHED(503),
    SERVICE_UNAVAILABLE(503, Duration.ofSeconds(5)),
    LOGIN_SERVICE_UNAVAILABLE(503),

    /** This and the next ones are only for the internal port. */
    JOB_TOKEN_INVALID(401),
    POD_PROOF_INVALID(403),
    SECOND_KEY_REFUSED(409),
    RESULT_EXISTS(409),
    ATTEMPT_OUTDATED(409);

    private final int status;
    private final Duration wait;

    ErrorCode(int status) {
        this(status, null);
    }

    ErrorCode(int status, Duration wait) {
        this.status = status;
        this.wait = wait;
    }

    public int status() {
        return status;
    }

    /** The time of "Retry-After" when the refusal names no other (docs/spec/03, section 7.1). */
    Optional<Duration> usualWait() {
        return Optional.ofNullable(wait);
    }

    /** The code as it is in the answer. */
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
