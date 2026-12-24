package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** T-ARC-17: gradle/libs.versions.toml is the only place with Java versions, all fixed numbers. */
@Covers({"NFR-43", "NFR-63"})
class CatalogueVersionsTest extends ArchitectureTest {

    private static final String CATALOGUE = "gradle/libs.versions.toml";

    private static final Pattern FIXED = Pattern.compile("\\d+(\\.\\d+)*");

    /** A line of the part [versions]. The group is empty when the value is not one text. */
    private static final Pattern VERSION_LINE =
            Pattern.compile("\\s*[\\w-]+\\s*=\\s*(?:\"([^\"]*)\"|.*)\\s*");

    /** A version in a line of a library or plugin. The groups are empty for a list of rules. */
    private static final Pattern INLINE =
            Pattern.compile(
                    "\\bversion\\s*=\\s*(?:\"([^\"]*)\"|\\{)|\\bversion\\.(?!ref\\b)\\w+"
                            + "|\"[^\":]+:[^\":]+:([^\"]*)\"");

    /** The same in a Gradle file, where no version may be. */
    private static final Pattern OUTSIDE =
            Pattern.compile("\"[\\w.-]+:[\\w.-]+:[^\"]+\"|\\)\\s*\\.?\\s*version\\s*\\(?\\s*\"");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-17",
                CatalogueVersionsTest::check,
                List.of(
                        versions("tink = \"check\""),
                        versions("tink = \"latest.release\""),
                        versions("tink = \"[1.0,2.0)\""),
                        versions("tink = \"1.+\""),
                        versions("tink = \"1.0-SNAPSHOT\""),
                        versions("tink = { strictly = \"1.0\" }"),
                        libraries("test = { module = \"test:test\", version = \"1.+\" }"),
                        libraries(
                                "test = { module = \"test:test\", version = { prefer = \"1\" } }"),
                        libraries("test = { module = \"test:test\", version.require = \"1.+\" }"),
                        libraries("test = \"test:test:1.+\""),
                        gradleFile("dependencies { api(\"test:test:1.0\") }"),
                        gradleFile("plugins { id(\"test\") version \"1.0\" }"),
                        gradleFile("plugins { id(\"test\").version(\"1.0\") }")),
                List.of());
    }

    private static PlantedFault versions(String line) {
        return new PlantedFault(CATALOGUE, "[versions]\n" + line + "\n");
    }

    private static PlantedFault libraries(String line) {
        return new PlantedFault(CATALOGUE, "[versions]\ntest = \"1.0\"\n[libraries]\n" + line);
    }

    private static PlantedFault gradleFile(String line) {
        return new PlantedFault("TEST-module/build.gradle.kts", line + "\n");
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings =
                new ArrayList<>(
                        repository.find(OUTSIDE, repository.pathsEndingWith(".gradle.kts", ".kt")));
        if (repository.has(CATALOGUE)) {
            String[] lines = repository.code(CATALOGUE).split("\n", -1);
            boolean versions = false;
            for (int index = 0; index < lines.length; index++) {
                String line = lines[index].strip();
                if (line.startsWith("[")) {
                    versions = line.equals("[versions]");
                } else if (!isFixed(line, versions ? VERSION_LINE : INLINE)) {
                    findings.add(new Finding(CATALOGUE, index + 1, line));
                }
            }
        }
        return findings;
    }

    private static boolean isFixed(String line, Pattern pattern) {
        Matcher version = pattern.matcher(line);
        while (version.find()) {
            String text = version.group(1);
            if (text == null && version.groupCount() == 2) {
                text = version.group(2);
            }
            if (text == null || !FIXED.matcher(text).matches()) {
                return false;
            }
        }
        return true;
    }
}
