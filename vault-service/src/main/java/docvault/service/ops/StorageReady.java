package docvault.service.ops;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

/** The ready path says no while S3 does not answer. The live path does not ask it. */
@Readiness
@Singleton
class StorageReady implements HealthCheck {

    private final StorageWatch watch;

    @Inject
    StorageReady(StorageWatch watch) {
        this.watch = watch;
    }

    @Override
    public HealthCheckResponse call() {
        return HealthCheckResponse.named("storage").status(watch.isThere()).build();
    }
}
