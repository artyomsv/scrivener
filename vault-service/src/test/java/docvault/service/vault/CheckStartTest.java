package docvault.service.vault;

import static docvault.service.vault.CheckSamples.NOW;
import static docvault.service.vault.CheckSamples.OWNER;
import static docvault.service.vault.CheckSamples.assertRefused;
import static docvault.service.vault.CheckSamples.caller;
import static docvault.service.vault.CheckSamples.callerFor;
import static docvault.service.vault.CheckSamples.method;
import static docvault.service.vault.CheckSamples.permitted;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.service.vault.CheckRules.Caller;
import docvault.service.vault.CheckRules.Request;
import docvault.service.vault.Decision.Permitted;
import docvault.service.web.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.EnumSource.Mode;

/** Which check may start, with which method, and when it is too many (docs/spec/01, 8.4 and 14). */
class CheckStartTest {

    /** A vault in the middle of two replacements, so each kind has two methods. */
    private static final UnlockMethod CODE = method(MethodKind.VAULT_CODE, MethodState.ACTIVE);

    private static final UnlockMethod NEW_CODE =
            method(MethodKind.VAULT_CODE, MethodState.UNTESTED);
    private static final UnlockMethod KEY = method(MethodKind.RECOVERY_KEY, MethodState.ACTIVE);
    private static final UnlockMethod NEW_KEY =
            method(MethodKind.RECOVERY_KEY, MethodState.ENROLLED);
    private static final List<UnlockMethod> METHODS = List.of(NEW_CODE, CODE, NEW_KEY, KEY);

    @ParameterizedTest
    @CsvSource({
        "UNLOCK, true, true, true",
        "ENROL_METHOD, true, false, true",
        "TEST_METHOD, false, false, true",
        "REPLACE_VAULT_CODE, false, false, true",
        "REPLACE_RECOVERY_KEY, false, false, true",
        "LOST_METHOD, false, false, true",
        "EXPORT, false, false, true",
        "GIVE_CONSENT, false, false, true",
        "DELETE_ACCOUNT, false, false, true",
        "INVITE_MEMBER, false, false, true"
    })
    void aPurposeNeedsItsVault(
            CheckPurpose purpose, boolean noKeyYet, boolean locked, boolean open) {
        assertEquals(noKeyYet, startsWith(purpose, VaultAccess.NO_KEY_YET));
        assertEquals(locked, startsWith(purpose, VaultAccess.LOCKED));
        assertEquals(open, startsWith(purpose, VaultAccess.OPEN));
    }

    private static boolean startsWith(CheckPurpose purpose, VaultAccess vault) {
        UnlockMethod method = method(MethodKind.VAULT_CODE, purpose.methodState());
        Request request = named(purpose, method);
        Decision<UnlockCheck> decision =
                CheckRules.start(caller(vault), request, List.of(method), NOW);
        if (decision instanceof Permitted<UnlockCheck>) {
            return true;
        }
        assertRefused(ErrorCode.VAULT_LOCKED, decision);
        return false;
    }

    @ParameterizedTest
    @EnumSource(
            mode = Mode.EXCLUDE,
            names = {"ENROL_METHOD", "TEST_METHOD"})
    void anActionTakesTheActiveMethodOfTheKind(CheckPurpose purpose) {
        assertEquals(CODE.id(), started(new Request(purpose, CODE.kind(), Optional.empty())));
        assertEquals(KEY.id(), started(new Request(purpose, KEY.kind(), Optional.empty())));
        assertEquals(CODE.id(), started(named(purpose, NEW_CODE)));
    }

    @Test
    void enrolmentAndTestTakeTheNamedMethod() {
        assertEquals(NEW_CODE.id(), started(named(CheckPurpose.ENROL_METHOD, NEW_CODE)));
        assertEquals(NEW_KEY.id(), started(named(CheckPurpose.TEST_METHOD, NEW_KEY)));
    }

    @Test
    void aNewCheckIsStartedAndLastsTwoMinutes() {
        Request request = named(CheckPurpose.EXPORT, CODE);
        UnlockCheck expected =
                new UnlockCheck(
                        OWNER,
                        CheckPurpose.EXPORT,
                        CODE.id(),
                        CheckState.STARTED,
                        NOW.plus(Duration.ofMinutes(2)));

        assertEquals(expected, permitted(start(request, METHODS)));
    }

    @Test
    void aMissingNameIsRefused() {
        for (CheckPurpose purpose : List.of(CheckPurpose.ENROL_METHOD, CheckPurpose.TEST_METHOD)) {
            Request request = new Request(purpose, MethodKind.VAULT_CODE, Optional.empty());
            assertRefused(ErrorCode.INVALID_FIELD, start(request, METHODS));
        }
    }

    @Test
    void aMethodThatDoesNotFitIsRefused() {
        Request otherKind =
                new Request(
                        CheckPurpose.ENROL_METHOD,
                        MethodKind.RECOVERY_KEY,
                        Optional.of(NEW_CODE.id()));

        for (Request request :
                List.of(
                        named(CheckPurpose.ENROL_METHOD, CODE),
                        named(CheckPurpose.ENROL_METHOD, NEW_KEY),
                        named(CheckPurpose.TEST_METHOD, NEW_CODE),
                        named(CheckPurpose.TEST_METHOD, KEY),
                        otherKind)) {
            assertRefused(ErrorCode.STATE_CONFLICT, start(request, METHODS));
        }
        Request unlock = new Request(CheckPurpose.UNLOCK, CODE.kind(), Optional.empty());
        assertRefused(ErrorCode.STATE_CONFLICT, start(unlock, List.of(NEW_CODE, KEY)));
    }

    /** Before the state of the vault, and also for a purpose that does not take the named one. */
    @ParameterizedTest
    @EnumSource
    void aMethodOfAnotherVaultIsNotFound(CheckPurpose purpose) {
        Request request = named(purpose, method(MethodKind.VAULT_CODE, purpose.methodState()));

        for (VaultAccess access : VaultAccess.values()) {
            assertRefused(
                    ErrorCode.NOT_FOUND, CheckRules.start(caller(access), request, METHODS, NOW));
        }
    }

    @Test
    void withoutASessionOnlyAVaultWithoutAKeyIsNotLocked() {
        List<UnlockMethod> untested = List.of(NEW_CODE);

        assertEquals(
                VaultAccess.NO_KEY_YET, VaultAccess.withoutSession(VaultState.SETUP, List.of()));
        assertEquals(
                VaultAccess.NO_KEY_YET, VaultAccess.withoutSession(VaultState.SETUP, untested));
        assertEquals(VaultAccess.LOCKED, VaultAccess.withoutSession(VaultState.SETUP, METHODS));
        assertEquals(VaultAccess.LOCKED, VaultAccess.withoutSession(VaultState.ACTIVE, untested));
    }

    @Test
    void tenFailuresInTenMinutesStopANewCheck() {
        Instant oldest = NOW.minus(Duration.ofMinutes(10)).plusMillis(1);
        List<Instant> nine = Collections.nCopies(9, NOW);

        assertRefused(ErrorCode.TOO_MANY_REQUESTS, startAfter(with(nine, oldest)));
        assertRefused(ErrorCode.TOO_MANY_REQUESTS, startAfter(with(with(nine, oldest), oldest)));
        permitted(startAfter(nine));
        permitted(startAfter(with(nine, oldest.minusMillis(1))));
        assertEquals(Duration.ofMinutes(10), FailureLimit.RETRY_AFTER);
    }

    private static List<Instant> with(List<Instant> times, Instant oneMore) {
        return Stream.concat(times.stream(), Stream.of(oneMore)).toList();
    }

    private static Decision<UnlockCheck> startAfter(List<Instant> failedAt) {
        Caller caller = new Caller(OWNER, VaultAccess.LOCKED, failedAt);
        return CheckRules.start(caller, named(CheckPurpose.UNLOCK, CODE), METHODS, NOW);
    }

    private static MethodId started(Request request) {
        return permitted(start(request, METHODS)).method();
    }

    private static Decision<UnlockCheck> start(Request request, List<UnlockMethod> methods) {
        return CheckRules.start(callerFor(request.purpose()), request, methods, NOW);
    }

    private static Request named(CheckPurpose purpose, UnlockMethod method) {
        return new Request(purpose, method.kind(), Optional.of(method.id()));
    }
}
