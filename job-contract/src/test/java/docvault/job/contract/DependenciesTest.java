package docvault.job.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** T-ARC-01 for this module: only the JDK. */
class DependenciesTest {

    @Test
    void thisModuleHasNoJarOfAnother() {
        assertEquals("", System.getProperty("docvault.mainJars"));
    }

    /** The control: the same way finds the jars of the tests. */
    @Test
    void theListNamesTheJarsOfTheTests() {
        assertTrue(System.getProperty("docvault.testJars").contains("junit-jupiter-api-"));
    }
}
