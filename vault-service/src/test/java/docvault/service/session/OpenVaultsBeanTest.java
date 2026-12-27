package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.crypto.KeyBytes;
import docvault.service.db.PoolSettings;
import docvault.service.ops.InstanceLockLost;
import docvault.service.ops.TestCertificate;
import docvault.service.vault.VaultId;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.event.Event;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.jupiter.api.Test;

/** The bean of the running service gets and sends its events, and uses the pools of the service. */
@Covers("NFR-02")
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
class OpenVaultsBeanTest {

    /** Stands for the job engine and the search. */
    @Singleton
    static class Listener {

        private final BlockingQueue<VaultId> opened = new LinkedBlockingQueue<>();
        private final BlockingQueue<VaultId> closed = new LinkedBlockingQueue<>();

        void opened(@Observes VaultOpened event) {
            opened.add(event.vault());
        }

        void closed(@Observes VaultClosed event) {
            closed.add(event.vault());
        }
    }

    @Inject OpenVaults vaults;
    @Inject Listener listener;
    @Inject Event<InstanceLockLost> lost;

    @Test
    void aLostInstanceLockDropsAnOpenVault() {
        // Another test class can have opened vaults of this bean before.
        listener.opened.clear();
        listener.closed.clear();
        try (TestMemory rows = new TestMemory(1);
                KeyBytes key = KeyBytes.random()) {
            String user = rows.users.add();
            VaultRef vault = rows.users.load(user);

            vaults.open(
                    vault, user, VaultKeys.only(key), () -> rows.addSession(user, TestMemory.IDLE));

            assertEquals(vault.id(), TestMemory.next(listener.opened));
            byte[] array =
                    TestMemory.keyArray(vaults.withVault(vault.id(), (tx, ref, open) -> open));
            assertArrayEquals(key.copy(), array);

            lost.fire(new InstanceLockLost());

            assertEquals(vault.id(), TestMemory.next(listener.closed));
            assertArrayEquals(new byte[32], array);
            assertTrue(vaults.openNow().isEmpty());
        }
    }
}
