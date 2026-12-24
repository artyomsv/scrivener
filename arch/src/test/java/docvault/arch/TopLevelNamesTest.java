package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-21: only known names exist at the top level of the repository, and AGENTS.md stays short.
 * So test output and private files do not get into Git by accident.
 */
@Covers("NFR-40")
class TopLevelNamesTest extends ArchitectureTest {

    private static final int MAX_LINES = 150;

    /** Part 09, section 2. Gradle never shows .gitignore and .gitattributes to a rule. */
    private static final Set<String> KNOWN =
            Set.of(
                    // Texts
                    "AGENTS.md",
                    "CHANGELOG.md",
                    "CONTRIBUTING.md",
                    "LICENSE",
                    "NOTICE",
                    "README.md",
                    "changelog.d",
                    "releases.json",
                    "design",
                    "docs",
                    // Gradle
                    "build-logic",
                    "build.gradle.kts",
                    "buildscript-gradle.lockfile",
                    "gradle",
                    "gradle.properties",
                    "gradlew",
                    "gradlew.bat",
                    "settings-gradle.lockfile",
                    "settings.gradle.kts",
                    // Modules
                    "agent",
                    "arch",
                    "docproc",
                    "e2e",
                    "fake-ai",
                    "gateway",
                    "job-contract",
                    "pack-api",
                    "pack-ch-zh-tax",
                    "sandbox-api",
                    "sandbox-docker",
                    "sandbox-k8s",
                    "sandbox-probe",
                    "sandbox-runner",
                    "stack-tests",
                    "text-index",
                    "ui",
                    "vault-crypto",
                    "vault-service",
                    "web",
                    // Checks, tools and deployment
                    ".dockerignore",
                    ".github",
                    ".gitleaks.toml",
                    "ci",
                    "deploy",
                    "testdata",
                    "tools");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-21",
                TopLevelNamesTest::check,
                List.of(
                        new PlantedFault("TEST-output/result.txt", "TEST-\n"),
                        new PlantedFault("TEST-notes.md", "TEST-\n"),
                        new PlantedFault("AGENTS.md", "TEST-\n".repeat(MAX_LINES + 1))),
                List.of());
    }

    @Test
    void theLastPermittedLineIsNoFault() {
        Repository repository =
                Repository.empty()
                        .with("AGENTS.md", "TEST-\n".repeat(MAX_LINES))
                        .with("docs/TEST.md", "TEST-\n".repeat(MAX_LINES + 1));

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        Set<String> seen = new HashSet<>(KNOWN);
        for (String path : repository.paths()) {
            String name = path.split("/", 2)[0];
            if (seen.add(name)) {
                findings.add(new Finding(path, 1, "unknown name at the top level: " + name));
            }
        }
        if (repository.has("AGENTS.md")) {
            long lines = repository.text("AGENTS.md").lines().count();
            if (lines > MAX_LINES) {
                String text = lines + " lines, the limit is " + MAX_LINES;
                findings.add(new Finding("AGENTS.md", MAX_LINES + 1, text));
            }
        }
        return findings;
    }
}
