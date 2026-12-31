package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-68")
class PagingTest {

    private static final String PAGES = "/api/test/pages";

    @ParameterizedTest
    @CsvSource({
        "'', 0, 50",
        "?limit=1, 0, 1",
        "?limit=200, 0, 200",
        "?offset=2147483647&limit=7, 2147483647, 7"
    })
    void aPageHasItsPlace(String query, int offset, int limit) throws Exception {
        HttpResponse<String> response = new TestApi().get(PAGES + query);

        assertEquals(200, response.statusCode(), response::body);
        JsonObject expected =
                new JsonObject(
                        """
                        {"items": ["TEST-item"], "total": 1, "offset": %d, "limit": %d}
                        """
                                .formatted(offset, limit));
        assertEquals(expected, new JsonObject(response.body()));
    }

    @ParameterizedTest
    @CsvSource({
        "limit, abc, wrong_format",
        "limit, 1.5, wrong_format",
        "limit, 0, too_small",
        "limit, -1, too_small",
        "limit, 201, too_large",
        "limit, 99999999999999999999, too_large",
        "offset, abc, wrong_format",
        "offset, -1, too_small",
        "offset, 2147483648, too_large"
    })
    void aBadNumberIsRefused(String name, String value, String code) throws Exception {
        TestApi.assertRefused(
                ErrorCode.INVALID_FIELD,
                "[{\"name\": \"%s\", \"code\": \"%s\"}]".formatted(name, code),
                new TestApi().get(PAGES + "?" + name + "=" + value));
    }

    @Test
    void allBadNumbersAreNamed() {
        Refusal refusal =
                assertThrows(Refusal.class, () -> new Paging(50).read("CANARY-value", "0"));

        assertEquals(
                List.of(
                        new FieldFault("offset", FieldCode.WRONG_FORMAT),
                        new FieldFault("limit", FieldCode.TOO_SMALL)),
                refusal.fields());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 201})
    void aWrongDefaultStopsTheStart(int usual) {
        assertThrows(IllegalArgumentException.class, () -> new Paging(usual));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "CANARY-name=0",
                "CANARYname=0",
                "limit=1&CANARY-name=CANARY-value",
                "limit=1&limit=2",
                "limit",
                "limit=",
                "limit=%31",
                "limit=1&",
                "Limit=1"
            })
    void anotherQueryIsMalformed(String query) throws Exception {
        TestApi.assertRefused(ErrorCode.MALFORMED_REQUEST, new TestApi().get(PAGES + "?" + query));
    }

    @Test
    void thePermittedParametersAreOnTheList() {
        assertTrue(QueryRules.isPermitted("offset=0&limit=1&after=0&active=true&confirm=frozen"));
        assertTrue(QueryRules.isPermitted("version=1&last=true&documents=0"));
        assertFalse(QueryRules.isPermitted("prompt=login"));
        assertFalse(QueryRules.isPermitted("limit=%zz"));
    }

    @Test
    void aPageShowsNoItemInItsText() {
        Page<String> page = Page.of(new PageParams(0, 50), List.of("CANARY-item"), 1);

        assertEquals("Page[1]", page.toString());
    }
}
