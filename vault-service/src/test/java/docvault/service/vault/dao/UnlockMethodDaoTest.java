package docvault.service.vault.dao;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.Tx;
import docvault.service.vault.MethodId;
import docvault.service.vault.MethodKind;
import docvault.service.vault.MethodState;
import docvault.service.vault.SealedVaultKey;
import docvault.service.vault.StoredMethod;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * T-ISO-06 for a DAO: no method of another user. Also the way of a method from UNTESTED to ACTIVE.
 */
@Covers("NFR-12")
class UnlockMethodDaoTest {

    private static final UnlockMethodDao DAO = new UnlockMethodDao();
    private static final byte[] PUBLIC_KEY = new byte[32];
    private static final byte[] SEALED = {1, 0};
    private static final byte[] SEALED_AGAIN = {1, 1};
    private static final byte[] LABEL = {1, 2};

    private static TestVaults vaults;

    @BeforeAll
    static void connect() {
        vaults = new TestVaults();
    }

    @AfterAll
    static void close() {
        vaults.close();
    }

    @Test
    void aNewMethodHasNoKeyAndCannotUnlock() {
        String user = vaults.add();
        MethodId id = add(user, MethodKind.VAULT_CODE);

        StoredMethod method = only(user);
        assertEquals(id, method.id());
        assertEquals(MethodKind.VAULT_CODE, method.kind());
        assertEquals(MethodState.UNTESTED, method.state());
        assertEquals(Optional.empty(), method.sealedVaultKey());
        assertEquals(Optional.empty(), method.lockedContent());
        assertEquals(Optional.empty(), method.lastUsedAt());
        assertFalse(vaults.holds(user, (tx, vault) -> DAO.activate(tx, vault, id)));
        assertFalse(vaults.holds(user, (tx, vault) -> DAO.used(tx, vault, id)));
        assertFalse(vaults.holds(user, (tx, vault) -> DAO.sealAgain(tx, vault, id, SEALED)));
    }

    @Test
    void aMethodBecomesActiveInTwoSteps() {
        String user = vaults.add();
        MethodId id = add(user, MethodKind.RECOVERY_KEY);

        assertTrue(enrol(user, id));
        assertEquals(MethodState.ENROLLED, only(user).state());
        SealedVaultKey key = only(user).sealedVaultKey().orElseThrow();
        assertArrayEquals(PUBLIC_KEY, key.publicKey());
        assertArrayEquals(SEALED, key.sealedKey());
        assertEquals(1, key.epoch());
        assertFalse(enrol(user, id), "a second key for the same method");
        assertFalse(vaults.holds(user, (tx, vault) -> DAO.used(tx, vault, id)));

        assertTrue(vaults.holds(user, (tx, vault) -> DAO.activate(tx, vault, id)));
        assertTrue(vaults.holds(user, (tx, vault) -> DAO.used(tx, vault, id)));
        assertTrue(vaults.holds(user, (tx, vault) -> DAO.saveContent(tx, vault, id, LABEL)));
        StoredMethod method = only(user);
        assertEquals(MethodState.ACTIVE, method.state());
        assertTrue(method.lastUsedAt().isPresent());
        assertArrayEquals(LABEL, method.lockedContent().orElseThrow());
    }

    @Test
    void aSecondNewMethodOfAKindIsAConflict() {
        String user = vaults.add();
        add(user, MethodKind.VAULT_CODE);
        add(user, MethodKind.RECOVERY_KEY);

        Refusal refusal = assertThrows(Refusal.class, () -> add(user, MethodKind.VAULT_CODE));

        assertEquals(ErrorCode.STATE_CONFLICT, refusal.code());
    }

    /** The order of docs/spec/01, section 16.1: delete, activate, new epoch, seal again. */
    @Test
    void aReplacementIsOneTransaction() {
        String user = vaults.add();
        MethodId old = add(user, MethodKind.VAULT_CODE);
        enrol(user, old);
        vaults.with(user, (tx, vault) -> DAO.activate(tx, vault, old));
        MethodId fresh = add(user, MethodKind.VAULT_CODE);
        enrol(user, fresh);

        vaults.with(
                user,
                (tx, vault) -> {
                    assertTrue(DAO.delete(tx, vault, old));
                    assertTrue(DAO.activate(tx, vault, fresh));
                    VaultRef next = TestVaults.raiseEpoch(tx);
                    assertTrue(DAO.sealAgain(tx, next, fresh, SEALED_AGAIN));
                    return next;
                });

        StoredMethod method = only(user);
        assertEquals(fresh, method.id());
        assertEquals(MethodState.ACTIVE, method.state());
        assertEquals(2, method.sealedVaultKey().orElseThrow().epoch());
        assertArrayEquals(SEALED_AGAIN, method.sealedVaultKey().orElseThrow().sealedKey());
        assertArrayEquals(PUBLIC_KEY, method.sealedVaultKey().orElseThrow().publicKey());
    }

    /** User B holds the proof of the vault of A, which no code can really do. */
    @Test
    void theVaultOfAnotherUserIsRefused() {
        String a = vaults.add();
        String b = vaults.add();
        MethodId id = add(a, MethodKind.VAULT_CODE);
        VaultRef vaultOfA = vaults.load(a);

        assertEquals(List.of(), vaults.asUser(b, tx -> DAO.all(tx, vaultOfA)));
        assertFalse(
                vaults.holds(
                        b, vaultOfA, (tx, vault) -> DAO.enrol(tx, vault, id, PUBLIC_KEY, SEALED)));
        assertFalse(
                vaults.holds(b, vaultOfA, (tx, vault) -> DAO.saveContent(tx, vault, id, LABEL)));
        assertFalse(vaults.holds(b, vaultOfA, (tx, vault) -> DAO.delete(tx, vault, id)));
        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () -> vaults.asUser(b, tx -> add(tx, vaultOfA, MethodKind.RECOVERY_KEY)));
        assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
        assertEquals(MethodState.UNTESTED, only(a).state());
    }

    /** The ID is right, but the vault is the own one. */
    @Test
    void aMethodOfAnotherVaultIsNotFound() {
        String a = vaults.add();
        String b = vaults.add();
        MethodId id = add(a, MethodKind.VAULT_CODE);

        assertFalse(enrol(b, id));
        assertFalse(vaults.holds(b, (tx, vault) -> DAO.delete(tx, vault, id)));
        assertEquals(id, only(a).id());
    }

    private static MethodId add(String user, MethodKind kind) {
        return vaults.with(user, (tx, vault) -> add(tx, vault, kind));
    }

    private static MethodId add(Tx tx, VaultRef vault, MethodKind kind) {
        MethodId id = new MethodId(UUID.randomUUID());
        DAO.add(tx, vault, id, kind);
        return id;
    }

    private static boolean enrol(String user, MethodId id) {
        return vaults.with(user, (tx, vault) -> DAO.enrol(tx, vault, id, PUBLIC_KEY, SEALED));
    }

    private static StoredMethod only(String user) {
        List<StoredMethod> methods = vaults.with(user, DAO::all);
        assertEquals(1, methods.size());
        return methods.getFirst();
    }
}
