package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-17: a forced version has a reason and a date. After 180 days a person looks at it again,
 * because an old entry later keeps the version of a library down.
 */
@Covers({"NFR-43", "NFR-63"})
class ForcedVersionsTest extends ArchitectureTest {

    private static final int MAX_DAYS = 180;

    private static final String LIST = "build-logic/src/main/kotlin/docvault/gradle/Forced.kt";

    private static final String JAVA_BASE =
            "build-logic/src/main/kotlin/docvault.java-base.gradle.kts";

    private static final Pattern ENTRY = Pattern.compile("(?<!class )\\bForced\\s*\\(");

    /** Module, reason and date of an entry. The version is a fixed number. */
    private static final Pattern FORM =
            Pattern.compile(
                    "Forced\\(\\s*\"([\\w.-]+:[\\w.-]+)\",\\s*\"\\d+(?:\\.\\d+)*[\\w.-]*\","
                            + "\\s*reason = \"([^\"]*)\",\\s*since = \"([^\"]*)\",?\\s*\\)");

    private static final Pattern OTHER_WAY =
            Pattern.compile("\\bforce\\s*\\(|\\bisForce\\b|\\bstrictly\\b|\"[\\w.:-]+!!");

    @Override
    Rule rule() {
        LocalDate today = Repository.today();
        return new Rule(
                "T-ARC-17",
                ForcedVersionsTest::check,
                List.of(
                        entry("1.0", "TEST-reason", today.minusDays(MAX_DAYS + 1).toString()),
                        entry("1.0", "TEST-reason", today.plusDays(1).toString()),
                        entry("1.0", "TEST-reason", "1970-13-01"),
                        entry("1.0", " ", today.toString()),
                        entry("1.+", "TEST-reason", today.toString()),
                        new PlantedFault(LIST, "val a = Forced(\"test:test\", \"1.0\")\n"),
                        new PlantedFault(
                                "TEST-module/build.gradle.kts",
                                "configurations.all { resolutionStrategy { force(libs.tink) } }\n"),
                        new PlantedFault(
                                "TEST-module/build.gradle.kts",
                                "dependencies { api(libs.tink) { version { strictly(\"1\") } } }\n"),
                        new PlantedFault(JAVA_BASE, "plugins { java }\n")),
                List.of(
                        new Allowed(
                                LIST,
                                "resolutionStrategy.force(",
                                "The one place that brings the list to Gradle")));
    }

    private static PlantedFault entry(String version, String reason, String since) {
        return new PlantedFault(
                LIST,
                "val a = Forced(\"test:test\", \"%s\", reason = \"%s\", since = \"%s\")\n"
                        .formatted(version, reason, since));
    }

    @Test
    void anEntryIsGoodUntilItsLastDay() {
        String last = Repository.today().minusDays(MAX_DAYS).toString();
        Repository repository =
                Repository.empty()
                        .with(JAVA_BASE, "forceVersions(forcedVersions)\n")
                        .with(LIST, entry("1.0", "TEST-reason", last).text());

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<String> gradleFiles = repository.pathsEndingWith(".gradle.kts", ".kt");
        List<Finding> findings = new ArrayList<>(repository.find(OTHER_WAY, gradleFiles));
        for (String path : gradleFiles) {
            String code = repository.code(path);
            Matcher entry = ENTRY.matcher(code);
            while (entry.find()) {
                String fault = faultOf(code, entry.start());
                if (!fault.isEmpty()) {
                    findings.add(Finding.at(path, code, entry.start(), fault));
                }
            }
        }
        if (repository.has(JAVA_BASE)
                && !repository.code(JAVA_BASE).contains("forceVersions(forcedVersions)")) {
            findings.add(new Finding(JAVA_BASE, 1, "does not use the forced versions"));
        }
        return findings;
    }

    private static String faultOf(String code, int start) {
        Matcher entry = FORM.matcher(code).region(start, code.length());
        if (!entry.lookingAt()) {
            return "a forced version is not in the form of part 09, section 3.2";
        }
        String module = entry.group(1);
        if (entry.group(2).isBlank()) {
            return module + " is forced without a reason";
        }
        try {
            LocalDate since = LocalDate.parse(entry.group(3));
            LocalDate today = Repository.today();
            if (since.isAfter(today)) {
                return module + " is forced since a day that is not here yet";
            }
            boolean old = since.isBefore(today.minusDays(MAX_DAYS));
            return old ? module + " is forced for more than " + MAX_DAYS + " days" : "";
        } catch (DateTimeParseException e) {
            return module + " is forced without a real date";
        }
    }
}
