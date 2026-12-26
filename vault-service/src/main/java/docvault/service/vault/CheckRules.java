package docvault.service.vault;

import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.web.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The rules of an unlock check as pure functions (docs/spec/01, sections 8.3 and 14). They read no
 * database and no clock. The caller stores what they answer.
 */
final class CheckRules {

    private static final String KEY_TYPE = "application/octet-stream";
    private static final int KEY_BYTES = 32;

    /**
     * The one who asks.
     *
     * @param failedAt when the failed checks of this user failed
     */
    record Caller(CheckOwner owner, VaultAccess vault, List<Instant> failedAt) {}

    /**
     * What the browser wants to start.
     *
     * @param named the method that the request names. It must be of this vault. Only ENROL_METHOD
     *     and TEST_METHOD take it
     */
    record Request(CheckPurpose purpose, MethodKind kind, Optional<MethodId> named) {}

    /** The head of the request with the unlock key. The key itself is not for these rules. */
    record KeyBody(String contentType, int length) {}

    private CheckRules() {}

    /**
     * Starts a check.
     *
     * @param methods the unlock methods of the vault of this user
     */
    static Decision<UnlockCheck> start(
            Caller caller, Request request, List<UnlockMethod> methods, Instant now) {
        if (FailureLimit.isReached(caller.failedAt(), now)) {
            return new Refused<>(ErrorCode.TOO_MANY_REQUESTS);
        }
        if (request.named().filter(id -> !isOneOf(methods, id)).isPresent()) {
            return new Refused<>(ErrorCode.NOT_FOUND);
        }
        if (!request.purpose().permits(caller.vault())) {
            return new Refused<>(ErrorCode.VAULT_LOCKED);
        }
        if (request.purpose().needsNamedMethod() && request.named().isEmpty()) {
            return new Refused<>(ErrorCode.INVALID_FIELD);
        }
        Optional<MethodId> meant =
                methods.stream()
                        .filter(method -> isMeant(request, method))
                        .map(UnlockMethod::id)
                        .findFirst();
        if (meant.isEmpty()) {
            return new Refused<>(ErrorCode.STATE_CONFLICT);
        }
        return new Permitted<>(
                UnlockCheck.start(caller.owner(), request.purpose(), meant.get(), now));
    }

    /** A method of another user is not in the list, so it is the same as one that never was. */
    private static boolean isOneOf(List<UnlockMethod> methods, MethodId id) {
        return methods.stream().anyMatch(method -> method.id().equals(id));
    }

    private static boolean isMeant(Request request, UnlockMethod method) {
        return method.kind() == request.kind()
                && method.state() == request.purpose().methodState()
                && (!request.purpose().needsNamedMethod()
                        || request.named().equals(Optional.of(method.id())));
    }

    /**
     * Steps 1 to 5 for the unlock key. The check that comes back is still STARTED: the steps 6 to 8
     * need the key, and only they can say KEY_RIGHT.
     *
     * @param found the check with the ID of the path
     * @param method the method of this check, if it still exists
     */
    static Decision<UnlockCheck> acceptKey(
            Caller caller,
            Optional<UnlockCheck> found,
            KeyBody body,
            Optional<UnlockMethod> method,
            Instant now) {
        if (FailureLimit.isReached(caller.failedAt(), now)) {
            return new Refused<>(ErrorCode.TOO_MANY_REQUESTS);
        }
        if (found.isEmpty() || !found.get().owner().equals(caller.owner())) {
            return new Refused<>(ErrorCode.NOT_FOUND);
        }
        UnlockCheck check = found.get();
        return faultOfCheck(check, caller.vault(), now)
                .or(() -> faultOfBody(body))
                .or(() -> faultOfMethod(check, method))
                .<Decision<UnlockCheck>>map(Refused::new)
                .orElseGet(() -> new Permitted<>(check));
    }

    private static Optional<ErrorCode> faultOfCheck(
            UnlockCheck check, VaultAccess vault, Instant now) {
        if (check.isTooOld(now)) {
            return Optional.of(ErrorCode.CHECK_EXPIRED);
        }
        if (check.state() != CheckState.STARTED) {
            return Optional.of(ErrorCode.STATE_CONFLICT);
        }
        return check.purpose().permits(vault)
                ? Optional.empty()
                : Optional.of(ErrorCode.VAULT_LOCKED);
    }

    private static Optional<ErrorCode> faultOfBody(KeyBody body) {
        if (!KEY_TYPE.equalsIgnoreCase(body.contentType())) {
            return Optional.of(ErrorCode.MEDIA_TYPE_REFUSED);
        }
        return body.length() == KEY_BYTES
                ? Optional.empty()
                : Optional.of(ErrorCode.MALFORMED_REQUEST);
    }

    private static Optional<ErrorCode> faultOfMethod(
            UnlockCheck check, Optional<UnlockMethod> method) {
        boolean good =
                method.filter(found -> found.id().equals(check.method()))
                        .filter(found -> found.state() == check.purpose().methodState())
                        .filter(found -> !found.listedForDeletion())
                        .isPresent();
        return good ? Optional.empty() : Optional.of(ErrorCode.UNLOCK_FAILED);
    }

    /** Uses a passed check for one action. Each fault has the same code, so it tells no reason. */
    static Decision<UnlockCheck> use(
            CheckOwner owner, CheckPurpose purpose, Optional<UnlockCheck> found, Instant now) {
        return found.filter(check -> check.owner().equals(owner))
                .filter(check -> check.purpose() == purpose)
                .map(check -> check.after(CheckEvent.USE, now))
                .filter(Permitted.class::isInstance)
                .orElseGet(() -> new Refused<>(ErrorCode.FRESH_CHECK_REQUIRED));
    }
}
