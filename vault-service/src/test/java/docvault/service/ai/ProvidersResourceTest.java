package docvault.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import docvault.arch.Covers;
import docvault.service.account.TestBrowser;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import jakarta.inject.Inject;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-OPS-18: what the browser learns about the AI providers. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers({"FR-92", "NFR-31"})
class ProvidersResourceTest {

    private static final String PATH = "/api/ai/providers";
    private static final JsonObject EMPTY = new JsonObject("{\"items\": []}");

    @Inject ObjectMapper mapper;

    /** The service of the tests has no provider, like the one that we ship. */
    @Test
    void withoutAProviderTheListIsEmpty() throws Exception {
        TestBrowser browser =
                TestBrowser.open().logIn(TestBrowser.person("TEST-providers", "TEST-sid"), "");

        HttpResponse<String> response = browser.get(PATH);

        assertEquals(200, response.statusCode(), response::body);
        assertEquals(EMPTY, new JsonObject(response.body()));
    }

    @Test
    void withoutALoginNobodyGetsTheList() throws Exception {
        HttpResponse<String> plain = TestBrowser.open().get(PATH);
        HttpResponse<String> script =
                TestBrowser.open().get(PATH, "X-Requested-With", "JavaScript");

        assertEquals(401, plain.statusCode());
        assertEquals("", plain.body());
        assertEquals(499, script.statusCode());
        assertEquals("", script.body());
    }

    /** The whole answer, so a price, an address or another new field is seen here. */
    @Test
    void aProviderShowsOnlyTheseFields() throws Exception {
        ProviderSample sample =
                ProviderSample.on()
                        .copyTo(1, "test-other")
                        .set(1, "name-key", "ai.provider.test-other.name")
                        .set(1, "country", "DE")
                        .set(1, "retention-class", "days-30")
                        .set(1, "consent-text-version", "2")
                        .set(1, "model-group", "test-group-2")
                        .choose("test-other");

        assertEquals(
                new JsonObject(
                        """
                        {
                          "items": [
                            {
                              "id": "test-provider",
                              "name": "ai.provider.test-provider.name",
                              "modelGroups": [{"id": "test-group", "name": "test-group"}],
                              "country": "CH",
                              "retentionClass": "none",
                              "textVersion": "1",
                              "isDefault": false
                            },
                            {
                              "id": "test-other",
                              "name": "ai.provider.test-other.name",
                              "modelGroups": [{"id": "test-group-2", "name": "test-group-2"}],
                              "country": "DE",
                              "retentionClass": "days-30",
                              "textVersion": "2",
                              "isDefault": true
                            }
                          ]
                        }
                        """),
                answer(sample));
    }

    /** Also when the configuration names it as the default. */
    @ParameterizedTest
    @CsvSource({
        "enabled, false",
        "retention-class, unknown",
        "trains-on-data, true",
        "models[0].price.input-micros-per-million, ''"
    })
    void aProviderThatIsOffIsNotInTheList(String key, String value) throws Exception {
        assertEquals(EMPTY, answer(ProviderSample.on().set(key, value).choose("test-provider")));
    }

    /** The JSON that the service makes from this configuration. */
    private JsonObject answer(ProviderSample sample) throws Exception {
        return new JsonObject(
                mapper.writeValueAsString(new ProvidersResource(sample.load()).list()));
    }
}
