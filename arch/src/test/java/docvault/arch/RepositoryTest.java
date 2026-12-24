package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RepositoryTest {

    private final Repository repository = Repository.ofThisBuild();

    @Test
    void seesEachKindOfFile() {
        for (String end : List.of(".java", ".gradle.kts", ".yml", ".md", ".sh", ".toml")) {
            List<String> paths = repository.pathsEndingWith(end);

            assertFalse(paths.isEmpty(), end);
            assertFalse(repository.text(paths.getFirst()).isEmpty(), end);
        }
        assertTrue(repository.pathsEndingWith("AGENTS.md").contains("AGENTS.md"));
    }

    @Test
    void doesNotSeeTheOutputOfABuild() {
        List<String> paths = repository.pathsEndingWith("");

        assertTrue(paths.stream().noneMatch(path -> path.contains("/build/")), paths::toString);
    }

    @Test
    void refusesAFileThatIsNoInput() {
        assertThrows(
                IllegalArgumentException.class, () -> repository.text("TEST-/not-in-the-list.md"));
    }
}
