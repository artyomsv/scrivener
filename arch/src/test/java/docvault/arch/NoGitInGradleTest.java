package docvault.arch;

import java.util.List;
import java.util.regex.Pattern;

/** T-ARC-30: no Gradle plugin reads Git, because JGit cannot read a SHA-256 repository. */
class NoGitInGradleTest extends ArchitectureTest {

    private static final Pattern GIT =
            Pattern.compile("(?i)ratchetFrom|git_attr|jgit|grgit|git-?version|git-properties");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-30",
                NoGitInGradleTest::check,
                List.of(
                        new PlantedFault(
                                "TEST-module/build.gradle.kts",
                                "spotless { ratchetFrom(\"origin/master\") }\n"),
                        new PlantedFault(
                                "TEST-module/build.gradle.kts",
                                "spotless { lineEndings = LineEnding.GIT_ATTRIBUTES }\n"),
                        new PlantedFault(
                                "gradle/libs.versions.toml",
                                "[plugins]\ngit = { id = \"org.ajoberstar.grgit\" }\n")),
                List.of());
    }

    private static List<Finding> check(Repository repository) {
        return repository.find(
                GIT, repository.pathsEndingWith(".gradle.kts", ".kt", "gradle/libs.versions.toml"));
    }
}
