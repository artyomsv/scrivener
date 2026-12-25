package docvault.service.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.ops.BuiltService;
import docvault.service.ops.InstanceLockLost;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

/** T-OPS-01: when the connection with the instance lock breaks, all open vaults are dropped. */
@Covers("NFR-61")
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
class BrokenLockTest {

    private static final String READY = "https://localhost:9000/q/health/ready";

    /** Stands for the list of open vaults, which does not exist yet. */
    @Singleton
    static class OpenVaults {

        private final AtomicInteger drops = new AtomicInteger();

        void dropAll(@Observes InstanceLockLost event) {
            drops.incrementAndGet();
        }

        int drops() {
            return drops.get();
        }
    }

    @Inject OpenVaults vaults;

    @ConfigProperty(name = "docvault.tls.certificate")
    Path certificate;

    @Test
    void aBrokenConnectionDropsTheVaultsAndTheServiceIsReadyAgainLater() throws Exception {
        HttpClient client = TestCertificate.clientFor(certificate);
        waitFor(client, 200);
        int before = vaults.drops();

        assertEquals("1", InstanceLockTest.breakTheConnection(TestDatabase.shared()));

        waitFor(client, 503);
        waitFor(client, 200);
        assertEquals(before + 1, vaults.drops());
    }

    private static void waitFor(HttpClient client, int status)
            throws IOException, InterruptedException {
        Instant end = Instant.now().plus(Duration.ofSeconds(30));
        while (BuiltService.get(client, READY).statusCode() != status) {
            assertTrue(Instant.now().isBefore(end), "No answer " + status);
            Thread.sleep(200);
        }
    }
}
