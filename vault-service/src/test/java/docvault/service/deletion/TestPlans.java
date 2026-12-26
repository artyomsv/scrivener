package docvault.service.deletion;

import docvault.service.db.Tx;
import docvault.service.deletion.dao.DeletionTaskDao;
import docvault.service.vault.dao.VaultRef;
import io.quarkus.test.Mock;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** The real one, until a test wants a fault right after the plan is written. */
@Mock
@Singleton
public class TestPlans extends Deletions {

    private final AtomicBoolean fails = new AtomicBoolean();

    @Inject
    public TestPlans(DeletionTaskDao tasks) {
        super(tasks);
    }

    /** Only the next plan. */
    public void failOnce() {
        fails.set(true);
    }

    @Override
    public void plan(Tx tx, VaultRef vault, DeletionTarget target, UUID targetId, Duration wait) {
        super.plan(tx, vault, target, targetId, wait);
        if (fails.getAndSet(false)) {
            throw new IllegalStateException("TEST-fault after the plan");
        }
    }
}
