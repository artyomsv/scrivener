package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.vault.Decision.Permitted;
import docvault.service.vault.Decision.Refused;
import docvault.service.web.ErrorCode;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Which method may follow which one in a vault in SETUP. */
@Covers({"FR-03", "FR-04", "FR-17"})
class NewMethodRulesTest {

    @ParameterizedTest
    @EnumSource
    void theFirstOfAKindReplacesNothing(MethodKind kind) {
        MethodKind other =
                kind == MethodKind.VAULT_CODE ? MethodKind.RECOVERY_KEY : MethodKind.VAULT_CODE;

        assertRemoves(null, ask(kind, null));
        assertRemoves(null, ask(kind, null, method(other, MethodState.ACTIVE)));
    }

    /** An "-" is a permitted call that removes nothing. */
    @ParameterizedTest
    @CsvSource({
        "VAULT_CODE, UNTESTED, state_conflict",
        "VAULT_CODE, ENROLLED, state_conflict",
        "VAULT_CODE, ACTIVE, -",
        "RECOVERY_KEY, UNTESTED, removed",
        "RECOVERY_KEY, ENROLLED, new_key",
        "RECOVERY_KEY, ACTIVE, -"
    })
    void theNamedOneDecides(MethodKind kind, MethodState state, String expected) {
        StoredMethod old = method(kind, state);

        assertEquals(expected, textOf(ask(kind, old.id(), old)));
        assertEquals("state_conflict", textOf(ask(kind, null, old)));
    }

    /** The second row of a kind makes room for the next try. */
    @ParameterizedTest
    @CsvSource({"UNTESTED, removed", "ENROLLED, new_key"})
    void theUnfinishedOneBesideAnActiveOneGoesAway(MethodState state, String expected) {
        for (MethodKind kind : MethodKind.values()) {
            StoredMethod active = method(kind, MethodState.ACTIVE);
            StoredMethod unfinished = method(kind, state);

            assertEquals(expected, textOf(ask(kind, active.id(), active, unfinished)));
        }
    }

    @Test
    void anotherKindIsWrongAndAnUnknownOneIsNotThere() {
        StoredMethod code = method(MethodKind.VAULT_CODE, MethodState.ACTIVE);
        StoredMethod key = method(MethodKind.RECOVERY_KEY, MethodState.UNTESTED);

        assertRefused(ErrorCode.STATE_CONFLICT, ask(MethodKind.RECOVERY_KEY, code.id(), code, key));
        assertRefused(ErrorCode.STATE_CONFLICT, ask(MethodKind.RECOVERY_KEY, code.id(), code));
        MethodId unknown = new MethodId(UUID.randomUUID());
        assertRefused(ErrorCode.NOT_FOUND, ask(MethodKind.RECOVERY_KEY, unknown, code, key));
        assertRefused(ErrorCode.NOT_FOUND, ask(MethodKind.RECOVERY_KEY, unknown));
    }

    @Test
    void onlyTheUnfinishedOneIsRemoved() {
        StoredMethod code = method(MethodKind.VAULT_CODE, MethodState.UNTESTED);
        StoredMethod active = method(MethodKind.RECOVERY_KEY, MethodState.ACTIVE);
        StoredMethod key = method(MethodKind.RECOVERY_KEY, MethodState.UNTESTED);

        assertRemoves(key, ask(MethodKind.RECOVERY_KEY, active.id(), code, active, key));
        assertRemoves(key, ask(MethodKind.RECOVERY_KEY, key.id(), code, active, key));
    }

    private static Decision<Optional<StoredMethod>> ask(
            MethodKind kind, MethodId replaces, StoredMethod... all) {
        return NewMethodRules.unfinished(kind, Optional.ofNullable(replaces), Arrays.asList(all));
    }

    private static StoredMethod method(MethodKind kind, MethodState state) {
        return new StoredMethod(
                new MethodId(UUID.randomUUID()),
                kind,
                state,
                Optional.empty(),
                Optional.empty(),
                Instant.EPOCH,
                Optional.empty());
    }

    private static String textOf(Decision<Optional<StoredMethod>> decision) {
        return switch (decision) {
            case Permitted<Optional<StoredMethod>>(Optional<StoredMethod> old) ->
                    old.map(one -> NewMethodRules.needsNewKey(one) ? "new_key" : "removed")
                            .orElse("-");
            case Refused<Optional<StoredMethod>>(ErrorCode code) -> code.toString();
        };
    }

    private static void assertRemoves(
            StoredMethod expected, Decision<Optional<StoredMethod>> decision) {
        assertEquals(new Permitted<>(Optional.ofNullable(expected)), decision);
    }

    private static void assertRefused(ErrorCode code, Decision<Optional<StoredMethod>> decision) {
        assertEquals(new Refused<>(code), decision);
    }
}
