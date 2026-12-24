package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** T-ARC-31: Java code names each type, so it has no "var" and no Lombok. */
@Covers("NFR-62")
class JavaWordsTest extends ArchitectureTest {

    private static final Pattern VAR_OR_LOMBOK = Pattern.compile("\\bvar\\s+\\w|\\blombok\\b");

    private static final Pattern LOMBOK = Pattern.compile("(?i)lombok");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-31",
                JavaWordsTest::check,
                List.of(
                        fault("class A { void a() { var b = 0; } }"),
                        fault("class A { void a() { for (var b : c) {} } }"),
                        fault("class A { B a = (var b, var c) -> 0; }"),
                        fault("import lombok.Data;"),
                        new PlantedFault(
                                "gradle/libs.versions.toml",
                                "a = { module = \"org.projectlombok:lombok\" }\n"),
                        new PlantedFault(
                                "TEST-module/build.gradle.kts",
                                "plugins { id(\"io.freefair.lombok\") }\n")),
                List.of());
    }

    private static PlantedFault fault(String code) {
        return new PlantedFault("TEST-module/src/main/java/docvault/test/A.java", code + "\n");
    }

    @Test
    void theWordInATextIsNoFault() {
        Repository repository =
                Repository.empty()
                        .with(
                                "TEST-module/A.java",
                                "// var a = 0\nclass A { int variable; String b = \"var c\"; }\n");

        assertEquals(List.of(), check(repository));
    }

    private static List<Finding> check(Repository repository) {
        List<Finding> findings = new ArrayList<>();
        findings.addAll(
                repository.findOutsideTexts(VAR_OR_LOMBOK, repository.pathsEndingWith(".java")));
        findings.addAll(repository.find(LOMBOK, repository.pathsEndingWith(".kts", ".toml")));
        return findings;
    }
}
