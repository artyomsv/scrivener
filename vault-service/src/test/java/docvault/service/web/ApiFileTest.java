package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.db.PoolSettings;
import docvault.service.ops.TestCertificate;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The OpenAPI file that Quarkus makes in the build. Here it also has the paths of the tests. */
@QuarkusTest
@WithTestResource(TestCertificate.class)
@WithTestResource(PoolSettings.class)
@Covers("NFR-68")
class ApiFileTest {

    private static String text;
    private static JsonObject file;

    @BeforeAll
    static void read() throws IOException {
        try (InputStream made =
                Thread.currentThread()
                        .getContextClassLoader()
                        .getResourceAsStream("META-INF/quarkus-generated-openapi-doc.JSON")) {
            text = new String(made.readAllBytes(), StandardCharsets.UTF_8);
        }
        file = new JsonObject(text);
    }

    /** Else the types of the UI have no name, or two paths share one. */
    @Test
    void eachMethodHasItsOwnNameAndItsState() {
        Set<String> names = new TreeSet<>();
        Map<String, JsonObject> operations = operationsOfTheProduct();
        operations.forEach((path, operation) -> {
            String name = operation.getString("operationId", "");
            assertTrue(name.matches("[a-z]+([A-Z][a-z]+)+"), path + " " + name);
            assertTrue(names.add(name), name);
            State.valueOf(operation.getString("x-needs", ""));
        });

        assertTrue(names.contains("publicConfigGet"), names::toString);
        assertEquals("A", operations.get("/api/me get").getString("x-needs"));
    }

    @Test
    void ourAnnotationsAreInTheFile() {
        JsonObject operation = operation("/api/test-needs/open", "get");

        assertEquals("V", operation.getString("x-needs"));
        assertEquals(
                new JsonArray(List.of("EXPORT")),
                operation("/api/test-needs/fresh/once", "post").getJsonArray("x-fresh-check"));
        assertEquals(true, operation.getBoolean("x-idempotent"));
        assertEquals(
                new JsonArray(List.of("not_found", "state_conflict")),
                operation.getJsonArray("x-errors"));
        assertEquals(
                true, operation("/api/test-needs/login-mark", "get").getBoolean("x-login-mark"));
        for (String name : List.of("x-fresh-check", "x-idempotent", "x-login-mark", "x-errors")) {
            assertNull(operation("/api/public-config", "get").getValue(name), name);
        }
    }

    @Test
    void anOptionalFieldIsNotRequiredAndAnEnumIsAListOfTexts() {
        assertEquals(
                new JsonArray(List.of("appState", "roles", "version")),
                schema("Me").getJsonArray("required"));
        assertEquals(new JsonArray(List.of("de", "en")), schema("Language").getJsonArray("enum"));
        assertEquals(
                new JsonArray(List.of("corpus-editor", "operator")),
                schema("Role").getJsonArray("enum"));
        assertEquals(
                schema("PublicConfig").getJsonObject("properties").fieldNames(),
                schema("PublicConfig").getJsonArray("required").stream()
                        .collect(Collectors.toSet()));
    }

    /** They would change with the place of the build, or tell where a service is. */
    @Test
    void noAddressAndNoReleaseAreInTheFile() {
        assertNull(file.getValue("servers"));
        assertEquals(
                new JsonObject("{\"title\": \"docvault\", \"version\": \"0\"}"),
                file.getJsonObject("info"));
        assertFalse(text.contains("://"), text);
    }

    private static Map<String, JsonObject> operationsOfTheProduct() {
        Map<String, JsonObject> operations = new TreeMap<>();
        for (String path : file.getJsonObject("paths").fieldNames()) {
            if (!path.startsWith("/api/test") && !path.startsWith("/api/TEST")) {
                JsonObject methods = file.getJsonObject("paths").getJsonObject(path);
                for (String method : methods.fieldNames()) {
                    operations.put(path + " " + method, methods.getJsonObject(method));
                }
            }
        }
        return operations;
    }

    private static JsonObject operation(String path, String method) {
        return file.getJsonObject("paths").getJsonObject(path).getJsonObject(method);
    }

    private static JsonObject schema(String name) {
        return file.getJsonObject("components").getJsonObject("schemas").getJsonObject(name);
    }
}
