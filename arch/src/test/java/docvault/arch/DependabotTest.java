package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** T-ARC-18: Dependabot knows each folder with versions, and keeps part 11, section 4.9. */
class DependabotTest extends ArchitectureTest {

    private static final String FILE = ".github/dependabot.yml";

    /** The weekdays of part 11, section 4.9. */
    private static final Map<String, String> DAYS =
            Map.of(
                    "gradle", "monday",
                    "github-actions", "tuesday",
                    "npm", "wednesday",
                    "pip", "thursday",
                    "docker", "friday");

    /** The updates that part 11, section 4.9 leaves out. All other entries leave out nothing. */
    private static final Map<String, String> LEFT_OUT =
            Map.of("gradle", "ignore: - dependency-name: \"io.quarkus*\" versions: [\"[3.41,)\"]");

    private static final Pattern ANY_ENTRY = Pattern.compile("package-ecosystem");

    private static final String GOOD =
            """
            version: 2
            updates:
              - package-ecosystem: npm
                directories:
                  - /TEST-a
                schedule:
                  interval: weekly
                  day: wednesday
                open-pull-requests-limit: 3
                cooldown:
                  default-days: 7
                groups:
                  npm:
                    applies-to: version-updates
                    patterns: ["*"]
                  npm-security:
                    applies-to: security-updates
                    patterns: ["*"]
            """;

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-18",
                DependabotTest::check,
                List.of(
                        new PlantedFault("TEST-module/Dockerfile", "FROM scratch\n"),
                        new PlantedFault("TEST-module/TEST.Dockerfile", "FROM scratch\n"),
                        new PlantedFault("TEST-module/package.json", "{}\n"),
                        new PlantedFault("TEST-module/requirements.lock", "\n"),
                        new PlantedFault("TEST-module/gradle.lockfile", "empty=\n"),
                        new PlantedFault("TEST-module/action.yml", "name: TEST\n"),
                        new PlantedFault(FILE, GOOD)),
                List.of());
    }

    @Test
    void aGoodFileHasNoFinding() {
        assertEquals(List.of(), findings(GOOD));
    }

    @Test
    void eachWrongSettingIsFound() {
        String wrongDay = "not weekly on wednesday";
        assertFinding(wrongDay, GOOD.replace("day: wednesday", "time: 01:00"));
        assertFinding(wrongDay, GOOD.replace("weekly", "daily"));
        assertFinding(wrongDay, GOOD.replace("wednesday", "monday"));
        assertFinding("not 1 to 3 open pull requests", GOOD.replace("limit: 3", "limit: 4"));
        assertFinding("not 1 to 3 open pull requests", GOOD.replace("limit: 3", "limit: 0"));
        assertFinding("less than 7 days of waiting", GOOD.replace("days: 7", "days: 6"));
        assertFinding("no group for version-updates", GOOD.replace("version-updates", "TEST"));
        assertFinding("no group for security-updates", GOOD.replace("security-updates", "TEST"));
        assertFinding(
                "no file for npm in /TEST-b",
                GOOD.replace("  - /TEST-a\n", "  - /TEST-a\n      - /TEST-b\n"));
    }

    @Test
    void onlyQuarkusFrom341IsLeftOut() {
        String wrong = "does not leave out exactly what part 11 names";
        String ignore =
                """
                    ignore:
                      - dependency-name: "io.quarkus*"
                        versions: ["[3.41,)"]
                """;
        String gradle = GOOD.replace("npm", "gradle").replace("wednesday", "monday");
        String good = gradle.replace("    groups:\n", ignore + "    groups:\n");
        String second = "  # TEST\n      - dependency-name: \"*\"\n    groups:\n";

        assertEquals(List.of(), gradleFindings(good));
        assertEquals(List.of(wrong), gradleFindings(gradle));
        assertEquals(List.of(wrong), gradleFindings(good.replace("3.41", "4.0")));
        assertEquals(List.of(wrong), gradleFindings(good.replace("io.quarkus*", "*")));
        assertEquals(List.of(wrong), gradleFindings(good.replace("    groups:\n", second)));
        assertFinding(wrong, GOOD.replace("    groups:\n", ignore + "    groups:\n"));
    }

    @Test
    void aSecondEntryIsFoundInEachLayout() {
        String entry = GOOD.substring(GOOD.indexOf("  - package-ecosystem"));

        assertFinding("a second entry for npm", GOOD + entry);
        assertFinding(
                "an entry does not start with package-ecosystem",
                GOOD + "  - directory: /TEST-a\n    package-ecosystem: npm\n");
    }

    @Test
    void anUnknownEcosystemHasNoWeekday() {
        assertEquals(
                List.of(
                        "Dependabot does not know /TEST-a for npm",
                        "no file for TEST in /TEST-a",
                        "no weekday in part 11 for TEST"),
                findings(GOOD.replace("ecosystem: npm", "ecosystem: TEST")));
    }

    @Test
    void aStarStandsForOneName() {
        assertEquals(List.of(), findings(GOOD.replace("/TEST-a", "/TEST-*")));
        assertEquals(
                List.of("Dependabot does not know /TEST-a for npm", "no file for npm in /*/a"),
                findings(GOOD.replace("/TEST-a", "/*/a")));
    }

    private static void assertFinding(String text, String file) {
        assertEquals(List.of(text), findings(file));
    }

    private static List<String> findings(String file) {
        Repository repository =
                Repository.empty().with("TEST-a/package.json", "{}").with(FILE, file);
        return check(repository).stream().map(Finding::text).toList();
    }

    private static List<String> gradleFindings(String file) {
        Repository repository =
                Repository.empty().with("TEST-a/gradle.lockfile", "empty=\n").with(FILE, file);
        return check(repository).stream().map(Finding::text).toList();
    }

    private static List<Finding> check(Repository repository) {
        List<DependabotEntry> entries = DependabotEntry.read(repository.code(FILE));
        List<DependabotManifest> manifests = DependabotManifest.of(repository);
        List<Finding> findings = new ArrayList<>();
        for (DependabotManifest manifest : manifests) {
            if (entries.stream().noneMatch(entry -> knows(entry, manifest, repository))) {
                String text =
                        "Dependabot does not know %s for %s"
                                .formatted(manifest.folder(), manifest.ecosystem());
                findings.add(new Finding(manifest.path(), 1, text));
            }
        }
        for (DependabotEntry entry : entries) {
            for (String folder : entry.folders()) {
                if (manifests.stream().noneMatch(file -> isIn(file, entry, folder, repository))) {
                    String text = "no file for " + entry.ecosystem() + " in " + folder;
                    findings.add(new Finding(FILE, entry.line(), text));
                }
            }
        }
        if (ANY_ENTRY.matcher(repository.code(FILE)).results().count() != entries.size()) {
            findings.add(new Finding(FILE, 1, "an entry does not start with package-ecosystem"));
        }
        findings.addAll(wrongSettings(entries));
        return List.copyOf(findings);
    }

    private static boolean knows(
            DependabotEntry entry, DependabotManifest manifest, Repository repository) {
        return entry.folders().stream()
                .anyMatch(folder -> isIn(manifest, entry, folder, repository));
    }

    private static boolean isIn(
            DependabotManifest manifest,
            DependabotEntry entry,
            String folder,
            Repository repository) {
        return manifest.ecosystem().equals(entry.ecosystem()) && manifest.isIn(folder, repository);
    }

    private static List<Finding> wrongSettings(List<DependabotEntry> entries) {
        List<Finding> findings = new ArrayList<>();
        Set<String> ecosystems = new HashSet<>();
        for (DependabotEntry entry : entries) {
            List<String> texts = new ArrayList<>();
            if (!ecosystems.add(entry.ecosystem())) {
                texts.add("a second entry for " + entry.ecosystem());
            }
            String day = DAYS.get(entry.ecosystem());
            if (day == null) {
                texts.add("no weekday in part 11 for " + entry.ecosystem());
            } else if (!day.equals(entry.day())) {
                texts.add("not weekly on " + day);
            }
            int limit = entry.limit().orElse(0);
            if (limit < 1 || limit > 3) {
                texts.add("not 1 to 3 open pull requests");
            }
            if (entry.waitingDays().orElse(0) < 7) {
                texts.add("less than 7 days of waiting");
            }
            if (!entry.leftOut().equals(LEFT_OUT.getOrDefault(entry.ecosystem(), ""))) {
                texts.add("does not leave out exactly what part 11 names");
            }
            for (String kind : List.of("version-updates", "security-updates")) {
                if (!entry.hasGroupFor(kind)) {
                    texts.add("no group for " + kind);
                }
            }
            texts.forEach(text -> findings.add(new Finding(FILE, entry.line(), text)));
        }
        return findings;
    }
}
