package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** T-ARC-34: other modules use the fake AI provider only for tests, and no image holds it. */
class FakeAiOnlyInTestsTest extends ArchitectureTest {

    private static final Pattern NOT_FOR_TESTS =
            Pattern.compile(
                    "(?<!\\btestImplementation\\(project\\(\":)fake-?ai", Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME = Pattern.compile("fake-?ai", Pattern.CASE_INSENSITIVE);

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-34",
                FakeAiOnlyInTestsTest::check,
                List.of(
                        gradle("implementation(project(\":fake-ai\"))"),
                        gradle("runtimeOnly(project(\":fake-ai\"))"),
                        gradle("implementation(projects.fakeAi)"),
                        new PlantedFault(
                                "deploy/images/TEST/Dockerfile", "COPY fake-ai/build/libs /app\n"),
                        new PlantedFault(
                                "deploy/images/docker-bake.hcl", "target \"fake-ai\" {}\n"),
                        new PlantedFault("deploy/local/compose.yml", "services:\n  fake-ai: {}\n")),
                List.of());
    }

    @Test
    void theUseInTestsIsNoFault() {
        Repository repository =
                Repository.empty()
                        .with(
                                "TEST-module/build.gradle.kts",
                                "dependencies { testImplementation(project(\":fake-ai\")) }\n")
                        .with("deploy/local/compose.e2e.yml", "services:\n  fake-ai: {}\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings =
                new ArrayList<>(
                        repository.find(
                                NOT_FOR_TESTS, repository.pathsEndingWith("/build.gradle.kts")));
        List<String> deployment =
                repository
                        .pathsEndingWith("Dockerfile", ".hcl", ".yml", ".yaml", ".lock", ".sh")
                        .stream()
                        .filter(path -> path.startsWith("deploy/"))
                        // The overlay of the browser tests starts it beside the product images.
                        .filter(path -> !path.equals("deploy/local/compose.e2e.yml"))
                        .toList();
        findings.addAll(repository.find(NAME, deployment));
        return findings;
    }

    private static PlantedFault gradle(String dependency) {
        return new PlantedFault(
                "TEST-module/build.gradle.kts", "dependencies { " + dependency + " }\n");
    }
}
