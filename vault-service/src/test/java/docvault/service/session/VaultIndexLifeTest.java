package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.PoolSettings;
import docvault.service.ops.InstanceLockLost;
import docvault.service.ops.TestCertificate;
import docvault.service.search.CatalogueEntry;
import docvault.service.search.TestIndexes;
import docvault.service.search.VaultIndex;
import docvault.service.search.VaultIndexes;
import docvault.service.vault.dao.VaultRef;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import java.lang.ref.WeakReference;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The index lives as long as its open vault, in the running service (docs/spec/05, 14.1). */
@Covers("NFR-02")
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
class VaultIndexLifeTest {

    private static final String MARKER = "CANARYwort";

    @Inject OpenVaults vaults;
    @Inject VaultIndexes indexes;
    @Inject Event<InstanceLockLost> lost;

    private TestMemory rows;

    @BeforeEach
    void start() {
        rows = new TestMemory(1);
    }

    @AfterEach
    void close() {
        lost.fire(new InstanceLockLost());
        rows.close();
    }

    /** The service still runs and holds its list of indexes. Java finds no way to this one. */
    @Test
    void afterALockNoReferenceToTheIndexIsLeft() {
        String user = rows.users.add();
        VaultRef vault = open(user);
        List<WeakReference<Object>> parts = fill(vault);
        System.gc();
        parts.forEach(part -> assertNotNull(part.get(), "proves nothing"));

        lost.fire(new InstanceLockLost());

        assertTrue(vaults.openNow().isEmpty());
        TestIndexes.until(() -> TestIndexes.areGone(parts));

        open(user);

        assertEquals(List.of(), indexOf(vault).documents());
        assertEquals(0, TestIndexes.count(indexOf(vault), MARKER));
    }

    @Test
    void theIndexOfAVaultIsNeverReachedWithAnotherUser() {
        VaultRef ownVault = open(rows.users.add());
        fill(ownVault);
        String other = rows.users.add();
        VaultRef otherVault = open(other);
        SessionName otherSession = rows.addSession(other, TestMemory.IDLE);

        assertEquals(List.of(), indexOf(otherVault).documents());
        assertEquals(0, TestIndexes.count(indexOf(otherVault), MARKER));
        assertEquals(2, TestIndexes.count(indexOf(ownVault), MARKER));
        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () ->
                                vaults.withVault(
                                        ownVault.id(),
                                        otherSession,
                                        (tx, ref, vault) -> indexes.of(vault)));
        assertEquals(ErrorCode.VAULT_LOCKED, refusal.code());
    }

    /** Without a use, nobody has asked for a session. */
    @Test
    void aVaultOutsideOfItsUseGivesNoIndex() {
        VaultRef ref = open(rows.users.add());
        OpenVault kept = vaults.withVault(ref.id(), (tx, row, vault) -> vault);

        assertThrows(IllegalStateException.class, () -> indexes.of(kept));
    }

    private VaultRef open(String user) {
        VaultRef vault = rows.users.load(user);
        try (KeyBytes key = KeyBytes.random()) {
            vaults.open(
                    vault, user, VaultKeys.only(key), () -> rows.addSession(user, TestMemory.IDLE));
        }
        return vault;
    }

    private VaultIndex indexOf(VaultRef vault) {
        return vaults.withVault(vault.id(), (tx, ref, open) -> indexes.of(open));
    }

    /** One document and one page with the marker. The caller holds no part of the index. */
    private List<WeakReference<Object>> fill(VaultRef vault) {
        VaultIndex index = indexOf(vault);
        CatalogueEntry document = TestIndexes.document(MARKER);
        index.update(List.of(document), List.of(TestIndexes.page(document, 1, MARKER)));
        return TestIndexes.weakly(index);
    }
}
