package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-ARC-01 for this module: only the JDK and Lucene. */
@Covers("NFR-06")
class DependenciesTest {

    @Test
    void onlyLucene() {
        String jars = System.getProperty("docvault.runtimeJars", "");

        assertTrue(jars.contains("lucene-core-"), "the list of jars is missing");
        assertEquals(List.of(), foreignJars(jars));
    }

    @Test
    void aForeignJarIsFound() {
        assertEquals(
                List.of("tink-0.jar", "not-lucene-0.jar"),
                foreignJars("lucene-core-0.jar,tink-0.jar,not-lucene-0.jar"));
    }

    private static List<String> foreignJars(String jars) {
        return Stream.of(jars.split(",", -1)).filter(jar -> !jar.startsWith("lucene-")).toList();
    }
}
