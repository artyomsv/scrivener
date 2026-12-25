package docvault.service.ops;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

/** The ready path says no while another instance works, or while nobody knows it. */
@Readiness
@Singleton
class InstanceReady implements HealthCheck {

    private final InstanceGuard guard;

    @Inject
    InstanceReady(InstanceGuard guard) {
        this.guard = guard;
    }

    @Override
    public HealthCheckResponse call() {
        return HealthCheckResponse.named("instance_lock").status(guard.isHeld()).build();
    }
}
