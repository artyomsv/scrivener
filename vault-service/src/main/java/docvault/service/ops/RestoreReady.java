package docvault.service.ops;

import docvault.service.deletion.AfterRestore;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

/**
 * The ready path says no in a restored database while records of the delete list are still there
 * (docs/spec/02, section 14.3). Else a person could see again what was deleted.
 */
@Readiness
@Singleton
class RestoreReady implements HealthCheck {

    private final AfterRestore restore;

    @Inject
    RestoreReady(AfterRestore restore) {
        this.restore = restore;
    }

    @Override
    public HealthCheckResponse call() {
        return HealthCheckResponse.named("after_restore").status(isOver()).build();
    }

    /** Without an answer of the database nobody knows it. */
    private boolean isOver() {
        try {
            return restore.isOver();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
