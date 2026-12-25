package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.service.ai.ProviderSample;
import docvault.service.db.PoolSettings;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** T-OPS-17: the built service runs with a bad provider, and its log holds no value of it. */
@Covers("FR-92")
class AiProvidersStartTest {

    private final TestCertificate certificate = new TestCertificate();
    private final PoolSettings pools = new PoolSettings();

    @AfterEach
    void deleteFiles() {
        certificate.stop();
        pools.stop();
    }

    /** The price of the good provider is from 1970, so it gives a warning. */
    @Test
    void theAppRunsWithoutTheBadProviders() throws Exception {
        int publicPort = BuiltService.freePort();
        Map<String, String> environment = BuiltServiceTest.environment(certificate, pools);
        environment.put("QUARKUS_HTTP_SSL_PORT", Integer.toString(publicPort));
        environment.putAll(
                ProviderSample.on()
                        .copyTo(1, "test-bad")
                        .set(1, "trains-on-data", "true")
                        .set(1, "key", "CANARY-key")
                        .set(
                                1,
                                "models[0].price.source",
                                "https://CANARY-user@prices.test/?key=CANARY-key")
                        .copyTo(2, "CANARY-id")
                        .environment());
        String config = "https://localhost:" + publicPort + "/api/public-config";
        HttpClient client = TestCertificate.clientFor(certificate.certificate());

        try (BuiltService service = BuiltService.start(environment)) {
            service.waitFor(client, config, 200);
            service.askToStop();
            service.exitCode();

            String all = service.allOutput();
            assertFalse(all.contains("CANARY-"), all);
            assertEquals(
                    List.of(
                            "ai_provider_off test-bad trains_on_data",
                            "ai_provider_off test-bad address_not_valid",
                            "ai_provider_off null id_not_valid",
                            "ai_provider_warned test-provider price_old"),
                    service.output()
                            .lines()
                            .map(JsonObject::new)
                            .filter(line -> line.getString("event").startsWith("ai_provider_"))
                            .map(AiProvidersStartTest::text)
                            .toList());
        }
    }

    private static String text(JsonObject line) {
        return String.join(
                " ",
                line.getString("event"),
                line.getString("provider"),
                line.getString("failureCode"));
    }
}
