package docvault.service.vault;

import docvault.service.web.ErrorCode;

/**
 * The answer of a rule. It is a value and no exception, because after a refusal the caller can have
 * something to store.
 */
sealed interface Decision<T> {

    record Permitted<T>(T result) implements Decision<T> {}

    /**
     * The caller answers with a Refusal of this code.
     *
     * <p>UNLOCK_FAILED also makes the check FAILED, see {@link CheckEvent#KEY_WRONG}. All other
     * codes leave it as it is. TOO_MANY_REQUESTS goes with {@link FailureLimit#RETRY_AFTER}.
     */
    record Refused<T>(ErrorCode code) implements Decision<T> {}
}
