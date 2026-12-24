package docvault.service.vault;

import static docvault.service.vault.CheckSamples.GOOD_BODY;
import static docvault.service.vault.CheckSamples.NOW;
import static docvault.service.vault.CheckSamples.OWNER;
import static docvault.service.vault.CheckSamples.assertRefused;
import static docvault.service.vault.CheckSamples.caller;
import static docvault.service.vault.CheckSamples.callerFor;
import static docvault.service.vault.CheckSamples.method;
import static docvault.service.vault.CheckSamples.permitted;
import static docvault.service.vault.CheckSamples.started;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.vault.CheckRules.Caller;
import docvault.service.vault.CheckRules.KeyBody;
import docvault.service.web.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A right and a wrong case for the steps 1 to 5 of docs/spec/01, section 8.3, and for the use of a
 * passed check. The first fault answers.
 */
class CheckKeyTest {

    private static final UnlockMethod METHOD = method(MethodKind.VAULT_CODE, MethodState.ACTIVE);
    private static final UnlockCheck CHECK = started(CheckPurpose.UNLOCK, METHOD);
    private static final Caller CALLER = callerFor(CheckPurpose.UNLOCK);
    private static final KeyBody BAD_BODY = new KeyBody("text/plain", 0);
    private static final Instant END = NOW.plus(Duration.ofMinutes(2));

    @ParameterizedTest
    @EnumSource(CheckPurpose.class)
    void aGoodRequestIsAccepted(CheckPurpose purpose) {
        for (MethodKind kind : MethodKind.values()) {
            UnlockMethod method = method(kind, purpose.methodState());
            UnlockCheck check = started(purpose, method);

            assertEquals(
                    check,
                    permitted(
                            CheckRules.acceptKey(
                                    callerFor(purpose),
                                    Optional.of(check),
                                    GOOD_BODY,
                                    Optional.of(method),
                                    END.minusMillis(1))));
        }
    }

    @Test
    void step1WantsACheckOfThisUserAndLogin() {
        Optional<UnlockCheck> old = Optional.of(CHECK);

        for (CheckOwner other :
                List.of(
                        new CheckOwner("TEST-other", OWNER.sid()),
                        new CheckOwner(OWNER.sub(), "TEST-other"))) {
            Caller caller = new Caller(other, VaultAccess.LOCKED, List.of());
            assertRefused(
                    ErrorCode.NOT_FOUND,
                    CheckRules.acceptKey(caller, old, BAD_BODY, Optional.empty(), END));
        }
        assertRefused(
                ErrorCode.NOT_FOUND,
                CheckRules.acceptKey(CALLER, Optional.empty(), BAD_BODY, Optional.empty(), END));
    }

    @ParameterizedTest
    @EnumSource(CheckState.class)
    void step2WantsAYoungCheck(CheckState state) {
        assertRefused(ErrorCode.CHECK_EXPIRED, accept(in(state), BAD_BODY, END));
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "STARTED")
    void step3WantsAStartedCheck(CheckState state) {
        assertRefused(ErrorCode.STATE_CONFLICT, accept(in(state), BAD_BODY, NOW));
    }

    @Test
    void afterStep3TheVaultMustStillBeOpen() {
        UnlockCheck check = started(CheckPurpose.EXPORT, METHOD);

        assertRefused(
                ErrorCode.VAULT_LOCKED,
                CheckRules.acceptKey(
                        caller(VaultAccess.LOCKED),
                        Optional.of(check),
                        BAD_BODY,
                        Optional.empty(),
                        NOW));
    }

    @Test
    void theFaultsOfSteps2And3ComeBeforeTheLockedVault() {
        Caller caller = caller(VaultAccess.LOCKED);
        UnlockCheck check = started(CheckPurpose.EXPORT, METHOD);
        Optional<UnlockCheck> started = Optional.of(check);
        Optional<UnlockCheck> failed =
                Optional.of(permitted(check.after(CheckEvent.KEY_WRONG, NOW)));
        Optional<UnlockMethod> method = Optional.of(METHOD);

        assertRefused(
                ErrorCode.CHECK_EXPIRED,
                CheckRules.acceptKey(caller, started, GOOD_BODY, method, END));
        assertRefused(
                ErrorCode.STATE_CONFLICT,
                CheckRules.acceptKey(caller, failed, GOOD_BODY, method, NOW));
    }

    @Test
    void step4WantsThirtyTwoRawBytes() {
        for (String type : new String[] {null, "", "application/json", "text/plain"}) {
            assertRefused(ErrorCode.MEDIA_TYPE_REFUSED, accept(CHECK, new KeyBody(type, 32), NOW));
        }
        for (int length : new int[] {0, 31, 33}) {
            KeyBody body = new KeyBody(GOOD_BODY.contentType(), length);
            assertRefused(ErrorCode.MALFORMED_REQUEST, accept(CHECK, body, NOW));
            assertRefused(
                    ErrorCode.MALFORMED_REQUEST,
                    CheckRules.acceptKey(CALLER, Optional.of(CHECK), body, Optional.empty(), NOW));
        }
    }

    @Test
    void step5WantsTheMethodOfTheCheck() {
        MethodId id = METHOD.id();
        MethodKind kind = METHOD.kind();

        for (Optional<UnlockMethod> wrong :
                List.of(
                        Optional.<UnlockMethod>empty(),
                        Optional.of(
                                new UnlockMethod(
                                        new MethodId(UUID.randomUUID()),
                                        kind,
                                        MethodState.ACTIVE,
                                        false)),
                        Optional.of(new UnlockMethod(id, kind, MethodState.UNTESTED, false)),
                        Optional.of(new UnlockMethod(id, kind, MethodState.ENROLLED, false)),
                        Optional.of(new UnlockMethod(id, kind, MethodState.ACTIVE, true)))) {
            assertRefused(
                    ErrorCode.UNLOCK_FAILED,
                    CheckRules.acceptKey(CALLER, Optional.of(CHECK), GOOD_BODY, wrong, NOW));
        }
    }

    @Test
    void tenFailuresStopTheKeyToo() {
        Caller caller = new Caller(OWNER, VaultAccess.LOCKED, Collections.nCopies(10, NOW));

        assertRefused(
                ErrorCode.TOO_MANY_REQUESTS,
                CheckRules.acceptKey(
                        caller, Optional.of(CHECK), GOOD_BODY, Optional.of(METHOD), NOW));
    }

    @Test
    void anActionUsesAPassedCheckOnce() {
        UnlockCheck passed = in(CheckState.PASSED);
        UnlockCheck used = permitted(use(OWNER, CheckPurpose.UNLOCK, passed, NOW));

        assertEquals(CheckState.USED, used.state());
        assertRefused(ErrorCode.FRESH_CHECK_REQUIRED, use(OWNER, CheckPurpose.UNLOCK, used, NOW));
    }

    @Test
    void anActionRefusesEachOtherCheckWithoutAReason() {
        UnlockCheck passed = in(CheckState.PASSED);
        CheckOwner otherUser = new CheckOwner("TEST-other", OWNER.sid());
        CheckOwner otherLogin = new CheckOwner(OWNER.sub(), "TEST-other");

        for (Decision<UnlockCheck> decision :
                List.of(
                        use(otherUser, CheckPurpose.UNLOCK, passed, NOW),
                        use(otherLogin, CheckPurpose.UNLOCK, passed, NOW),
                        use(OWNER, CheckPurpose.EXPORT, passed, NOW),
                        use(OWNER, CheckPurpose.UNLOCK, passed, END),
                        use(OWNER, CheckPurpose.UNLOCK, CHECK, NOW),
                        use(OWNER, CheckPurpose.UNLOCK, in(CheckState.FAILED), NOW),
                        CheckRules.use(OWNER, CheckPurpose.UNLOCK, Optional.empty(), NOW))) {
            assertRefused(ErrorCode.FRESH_CHECK_REQUIRED, decision);
        }
    }

    @Test
    void theOwnerIsInNoText() {
        assertFalse(CHECK.toString().contains("TEST-"));
    }

    private static Decision<UnlockCheck> use(
            CheckOwner owner, CheckPurpose purpose, UnlockCheck check, Instant now) {
        return CheckRules.use(owner, purpose, Optional.of(check), now);
    }

    private static Decision<UnlockCheck> accept(UnlockCheck check, KeyBody body, Instant now) {
        return CheckRules.acceptKey(CALLER, Optional.of(check), body, Optional.of(METHOD), now);
    }

    private static UnlockCheck in(CheckState state) {
        return new UnlockCheck(OWNER, CHECK.purpose(), METHOD.id(), state, END);
    }
}
