package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.vault.ActiveRelock.MethodRules;
import docvault.service.vault.MethodLists.OurList;
import docvault.service.vault.dao.VaultRow;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.lang.reflect.Constructor;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Which methods stay after a key change (docs/spec/01, section 16.1, step 4). */
@Covers("FR-03")
class MethodRulesTest {

    private static final StoredMethod CODE = method(MethodKind.VAULT_CODE, MethodState.ACTIVE);
    private static final StoredMethod PAPER = method(MethodKind.RECOVERY_KEY, MethodState.ACTIVE);
    private static final StoredMethod NEW_CODE =
            method(MethodKind.VAULT_CODE, MethodState.ENROLLED);
    private static final StoredMethod NEW_PAPER =
            method(MethodKind.RECOVERY_KEY, MethodState.ENROLLED);

    @Test
    void theTestedMethodTakesThePlaceOfItsKind() throws Exception {
        assertEquals(
                List.of(PAPER.id(), NEW_CODE.id()),
                staying(Optional.of(NEW_CODE.id()), CODE, PAPER, NEW_CODE, NEW_PAPER));
    }

    /** After a restore, only the recovery key is ACTIVE. The new code that nobody tested goes. */
    @Test
    void aKindWithoutAnActiveMethodNeedsNone() throws Exception {
        assertEquals(List.of(PAPER.id()), staying(Optional.empty(), PAPER, NEW_CODE));
        assertEquals(
                List.of(NEW_PAPER.id()),
                staying(Optional.of(NEW_PAPER.id()), PAPER, NEW_CODE, NEW_PAPER));
    }

    @Test
    void theLastWayIntoTheVaultNeverGoes() {
        assertRefused(NEW_CODE, NEW_PAPER);
        assertRefused();
    }

    @Test
    void aKindNeverHasTwoWays() {
        assertRefused(CODE, method(MethodKind.VAULT_CODE, MethodState.ACTIVE), PAPER);
    }

    private static void assertRefused(StoredMethod... all) {
        Refusal refusal = assertThrows(Refusal.class, () -> staying(Optional.empty(), all));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
    }

    private static List<MethodId> staying(Optional<MethodId> tested, StoredMethod... all)
            throws ReflectiveOperationException {
        // Only a check of the stored list makes one, and this test has no database.
        Constructor<OurList> list =
                OurList.class.getDeclaredConstructor(VaultRow.class, List.class);
        list.setAccessible(true);
        return MethodRules.staying(list.newInstance(null, List.of(all)), tested).methods().stream()
                .map(StoredMethod::id)
                .toList();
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
