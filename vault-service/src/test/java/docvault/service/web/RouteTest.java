package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.Path;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RouteTest {

    /** Without its constant, a new path would be "none" in the log. No resource is internal. */
    @Test
    void theListHasEachPathOfTheResources() throws Exception {
        Set<String> listed =
                Arrays.stream(Route.values())
                        .filter(route -> route != Route.NONE)
                        .map(Route::toString)
                        .filter(path -> path.startsWith("/api/"))
                        .collect(Collectors.toCollection(TreeSet::new));

        Set<String> paths = new TreeSet<>();
        for (Class<?> type : productClasses()) {
            paths.addAll(paths(type));
        }

        assertTrue(paths.contains("/api/public-config"), paths::toString);
        // Quarkus itself answers this one.
        assertTrue(paths.add("/api/auth/logout"));
        assertEquals(paths, listed);
    }

    @Test
    void aTemplateFitsOnlyItsPaths() {
        Pattern pattern = Route.patternOf("/api/test/{testId}/parts/{number}");

        assertTrue(pattern.matcher("/api/test/CANARY-1/parts/0").matches());
        for (String other :
                List.of(
                        "/api/test/CANARY-1/parts",
                        "/api/test//parts/0",
                        "/api/test/CANARY-1/parts/0/CANARY-2",
                        "/api/test/CANARY-1/CANARY-2/parts/0",
                        "/CANARY-3/api/test/CANARY-1/parts/0")) {
            assertFalse(pattern.matcher(other).matches(), other);
        }
        assertFalse(Route.patternOf("/api/a.b").matcher("/api/aXb").matches());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "/",
                "none",
                "/api/CANARY-path",
                "/api/public-config/",
                "/api/public-config/CANARY-path",
                "/api/public-config;CANARY-a=b",
                "/api/public%2Dconfig"
            })
    void aPathWithoutATemplateIsNone(String path) {
        assertEquals("none", Route.of(path).toString());
    }

    @Test
    void theFixedTextsAreTheOnlyOnes() {
        assertEquals("/api/public-config", Route.of("/api/public-config").toString());
        assertEquals("none", Route.of(null).toString());
        assertEquals(RequestMethod.GET, RequestMethod.of("GET"));
        assertEquals(RequestMethod.OTHER, RequestMethod.of("CANARY"));
        assertEquals(RequestMethod.OTHER, RequestMethod.of("get"));
    }

    private static List<Class<?>> productClasses()
            throws IOException, URISyntaxException, ClassNotFoundException {
        java.nio.file.Path root =
                java.nio.file.Path.of(
                        Route.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> names;
        try (Stream<java.nio.file.Path> files = Files.walk(root)) {
            names =
                    files.map(file -> root.relativize(file).toString().replace('\\', '/'))
                            .filter(name -> name.endsWith(".class"))
                            .map(name -> name.replace(".class", "").replace('/', '.'))
                            .toList();
        }
        List<Class<?>> types = new ArrayList<>();
        for (String name : names) {
            // nosemgrep: unsafe-reflection the names are the files of our own build
            types.add(Class.forName(name, false, Route.class.getClassLoader()));
        }
        return types;
    }

    private static Set<String> paths(Class<?> type) {
        Set<String> paths = new TreeSet<>();
        Path start = type.getAnnotation(Path.class);
        if (start == null) {
            return paths;
        }
        for (Method method : type.getMethods()) {
            Path end = method.getAnnotation(Path.class);
            if (end != null) {
                paths.add(start.value() + end.value());
            } else if (answersRequests(method)) {
                paths.add(start.value());
            }
        }
        return paths;
    }

    /** GET, POST and the others are annotations with the annotation HttpMethod. */
    private static boolean answersRequests(Method method) {
        return Arrays.stream(method.getAnnotations())
                .anyMatch(found -> found.annotationType().isAnnotationPresent(HttpMethod.class));
    }
}
