package docvault.service.vault;

import static docvault.service.vault.CheckSamples.GOOD_BODY;
import static docvault.service.vault.CheckSamples.NOW;
import static docvault.service.vault.CheckSamples.OWNER;
import static docvault.service.vault.CheckSamples.assertRefused;
import static docvault.service.vault.CheckSamples.callerFor;
import static docvault.service.vault.CheckSamples.method;
import static docvault.service.vault.CheckSamples.permitted;
import static docvault.service.vault.CheckSamples.started;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.service.vault.Decision.Permitted;
import docvault.service.web.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Each change of the state of a check, permitted and forbidden (docs/spec/01, section 14). */
class CheckStateTest {

    /** Written by hand from the picture of the specification. All others are forbidden. */
    private static final Map<CheckState, Map<CheckEvent, CheckState>> PERMITTED =
            Map.of(
                    CheckState.STARTED,
                    Map.of(
                            CheckEvent.KEY_RIGHT, CheckState.PASSED,
                            CheckEvent.KEY_WRONG, CheckState.FAILED,
                            CheckEvent.NEWER_CHECK, CheckState.EXPIRED),
                    CheckState.PASSED,
                    Map.of(CheckEvent.USE, CheckState.USED));

    private static final Instant END = NOW.plus(Duration.ofMinutes(2));

    @ParameterizedTest
    @EnumSource(CheckState.class)
    void onlyTheNamedChangesArePermitted(CheckState state) {
        for (CheckEvent event : CheckEvent.values()) {
            CheckState next = PERMITTED.getOrDefault(state, Map.of()).get(event);
            Decision<UnlockCheck> decision = check(state).after(event, NOW);

            if (next == null) {
                assertRefused(ErrorCode.STATE_CONFLICT, decision);
            } else {
                assertEquals(next, permitted(decision).state());
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
        "STARTED, EXPIRED",
        "PASSED, EXPIRED",
        "USED, USED",
        "FAILED, FAILED",
        "EXPIRED, EXPIRED"
    })
    void aCheckOfTwoMinutesIsExpired(CheckState before, CheckState after) {
        UnlockCheck check = check(before);

        assertEquals(before, check.at(END.minusMillis(1)).state());
        assertEquals(after, check.at(END).state());
        assertFalse(check.isTooOld(END.minusMillis(1)));
        assertTrue(check.isTooOld(END));
    }

    @Test
    void anOldCheckPermitsNoChange() {
        for (CheckState state : CheckState.values()) {
            for (CheckEvent event : CheckEvent.values()) {
                assertRefused(ErrorCode.STATE_CONFLICT, check(state).after(event, END));
            }
        }
    }

    @Test
    void thePassedCheckGetsNewTwoMinutes() {
        Instant late = END.minusSeconds(1);
        UnlockCheck passed = permitted(check(CheckState.STARTED).after(CheckEvent.KEY_RIGHT, late));

        assertEquals(late.plus(Duration.ofMinutes(2)), passed.expiresAt());
        UnlockCheck used = permitted(passed.after(CheckEvent.USE, END));
        assertEquals(passed.expiresAt(), used.expiresAt());
    }

    @Test
    void aNewerCheckLeavesThePassedOne() {
        Decision<UnlockCheck> decision =
                check(CheckState.PASSED).after(CheckEvent.NEWER_CHECK, NOW);

        assertRefused(ErrorCode.STATE_CONFLICT, decision);
    }

    /** Goes each way without the right key. Then the right key shows that the way is open. */
    @ParameterizedTest
    @EnumSource(CheckPurpose.class)
    void noCheckPassesWithoutTheKey(CheckPurpose purpose) {
        for (MethodKind kind : MethodKind.values()) {
            UnlockMethod method = method(kind, purpose.methodState());
            UnlockCheck start = started(purpose, method);
            UnlockCheck accepted =
                    permitted(
                            CheckRules.acceptKey(
                                    callerFor(purpose),
                                    Optional.of(start),
                                    GOOD_BODY,
                                    Optional.of(method),
                                    NOW));

            assertEquals(CheckState.STARTED, accepted.state());
            assertEquals(
                    EnumSet.of(CheckState.STARTED, CheckState.FAILED, CheckState.EXPIRED),
                    reachable(accepted, EnumSet.complementOf(EnumSet.of(CheckEvent.KEY_RIGHT))));
            assertEquals(
                    EnumSet.allOf(CheckState.class),
                    reachable(accepted, EnumSet.allOf(CheckEvent.class)));
        }
    }

    private static Set<CheckState> reachable(UnlockCheck start, Set<CheckEvent> events) {
        Set<CheckState> seen = EnumSet.of(start.state());
        Deque<UnlockCheck> open = new ArrayDeque<>(Set.of(start));
        while (!open.isEmpty()) {
            UnlockCheck check = open.remove();
            for (CheckEvent event : events) {
                if (check.after(event, NOW) instanceof Permitted<UnlockCheck>(UnlockCheck next)
                        && seen.add(next.state())) {
                    open.add(next);
                }
            }
        }
        return seen;
    }

    private static UnlockCheck check(CheckState state) {
        MethodId method = method(MethodKind.VAULT_CODE, MethodState.ACTIVE).id();
        return new UnlockCheck(OWNER, CheckPurpose.EXPORT, method, state, END);
    }
}
