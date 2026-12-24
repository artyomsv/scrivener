package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Base class of all rules. A subclass gives one rule, and both tests run for it. */
abstract class ArchitectureTest {

    abstract Rule rule();

    @Test
    void theRepositoryKeepsTheRule() {
        assertEmpty(rule().problems(Repository.ofThisBuild()));
    }

    @Test
    void theRuleFindsEachPlantedFault() {
        assertEmpty(rule().selfTestProblems(Repository.ofThisBuild()));
    }

    private static void assertEmpty(List<String> problems) {
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
    }
}
