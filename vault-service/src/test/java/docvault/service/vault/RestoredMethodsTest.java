package docvault.service.vault;

import static docvault.service.vault.MethodKind.RECOVERY_KEY;
import static docvault.service.vault.MethodKind.VAULT_CODE;
import static docvault.service.vault.MethodState.ACTIVE;
import static docvault.service.vault.MethodState.ENROLLED;
import static docvault.service.vault.MethodState.UNTESTED;
import static docvault.service.vault.RestoredUse.PERMITTED;
import static docvault.service.vault.RestoredUse.REFUSED;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-OPS-23: when an old unlock method is refused (docs/spec/01, section 6.2). */
@Covers({"FR-05", "NFR-54"})
class RestoredMethodsTest {

    private final StoredMethod code = method(VAULT_CODE, ACTIVE);
    private final StoredMethod paper = method(RECOVERY_KEY, ACTIVE);

    @Test
    void withoutARestoreNoMethodIsAnOldOne() {
        assertEquals(Map.of(), uses(List.of(), code, paper));
        // The row went with a key change, and its task was left.
        assertEquals(Map.of(), uses(List.of(method(VAULT_CODE, ACTIVE)), code, paper));
    }

    @Test
    void anOldMethodIsRefusedWhileAnotherOneWorks() {
        assertEquals(Map.of(code.id(), REFUSED), uses(List.of(code), code, paper));
        assertEquals(Map.of(paper.id(), REFUSED), uses(List.of(paper), code, paper));
    }

    /** Nothing else opens the papers. */
    @Test
    void theLastMethodsOfAVaultAreNeverRefused() {
        assertEquals(
                Map.of(code.id(), PERMITTED, paper.id(), PERMITTED),
                uses(List.of(code, paper), code, paper));
        assertEquals(Map.of(code.id(), PERMITTED), uses(List.of(code), code));
    }

    /** An unfinished method opens nothing, so it does not count as another one. */
    @Test
    void anUnfinishedMethodOpensNothing() {
        for (MethodState state : List.of(UNTESTED, ENROLLED)) {
            StoredMethod unfinished = method(RECOVERY_KEY, state);

            assertEquals(Map.of(code.id(), PERMITTED), uses(List.of(code), code, unfinished));
            assertEquals(
                    Map.of(unfinished.id(), REFUSED), uses(List.of(unfinished), code, unfinished));
            assertEquals(
                    Map.of(code.id(), PERMITTED, unfinished.id(), REFUSED),
                    uses(List.of(code, unfinished), code, unfinished));
        }
    }

    private static Map<MethodId, RestoredUse> uses(List<StoredMethod> old, StoredMethod... all) {
        Set<UUID> ids =
                old.stream().map(method -> method.id().value()).collect(Collectors.toSet());
        return RestoredMethods.usesOf(ids, Stream.of(all).toList());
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
}
