package docvault.arch;

import java.util.List;
import java.util.regex.Pattern;

/**
 * T-ARC-28: the release builds nothing. It only checks and publishes what the tests have seen, so
 * neither its workflow nor its script holds a build command (part 11, section 10.3).
 */
@Covers("NFR-60")
class ReleaseBuildsNothingTest extends ArchitectureTest {

    private static final String WORKFLOW = ".github/workflows/release.yml";

    private static final String SCRIPT = "ci/release-check.sh";

    private static final Pattern BUILD =
            Pattern.compile(
                    "\\bgradlew?\\b|\\bnpm\\b|\\bdocker\\s+build\\b|\\bbuildx\\b|\\bbuild\\.sh\\b");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-28",
                ReleaseBuildsNothingTest::check,
                List.of(
                        new PlantedFault(WORKFLOW, "run: ./gradlew build\n"),
                        new PlantedFault(WORKFLOW, "run: npm ci\n"),
                        new PlantedFault(WORKFLOW, "run: docker build .\n"),
                        new PlantedFault(WORKFLOW, "run: docker buildx bake\n"),
                        new PlantedFault(SCRIPT, "ci/build.sh images\n")),
                List.of());
    }

    private static List<Finding> check(Repository repository) {
        return repository.find(BUILD, repository.pathsEndingWith(WORKFLOW, SCRIPT));
    }
}
