package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * T-ARC-03: the core does not know the pack. No code, table or path of it holds a word of the tax
 * pack. The name of the pack holds such a word too.
 */
@Covers("FR-86")
class NoPackInCoreTest extends ArchitectureTest {

    private static final Pattern WORD =
            Pattern.compile("(?iu)(?<!syn)tax|z(?:ue?|\u00fc)rich|steuer|ech[-_]?0");

    /** Java modules that may know the pack. Each other one, also a new one, is in the core. */
    private static final Set<String> NOT_CORE = Set.of(Modules.PACK, "arch", "stack-tests");

    /** vault-service loads the pack at run time. T-ARC-01 looks at this one line. */
    private static final Pattern GRADLE = Pattern.compile("[^/]+/[^/]*gradle[^/]*");

    /** Files with text. Of all others, only the path counts. */
    private static final String[] TEXT = {
        ".java",
        ".kt",
        ".sql",
        ".py",
        ".sh",
        ".yml",
        ".yaml",
        ".json",
        ".properties",
        ".toml",
        ".xml",
        ".html",
        ".txt",
        ".csv",
        "Dockerfile"
    };

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-03",
                NoPackInCoreTest::check,
                List.of(
                        java("import docvault.pack.chzhtax.Pack;"),
                        java("class A { int taxYear; }"),
                        java("class A { String a = \"Steuererkl\u00e4rung\"; }"),
                        java("class A { String a = \"Z\u00fcrich\"; }"),
                        java("class A { String a = \"eCH-0196\"; }"),
                        java("class Ech0196Reader {}"),
                        new PlantedFault(
                                "vault-service/src/main/resources/db/migration/V0__TEST.sql",
                                "CREATE TABLE test.tax_period (id INT);\n"),
                        new PlantedFault("vault-service/src/main/java/zurich/A.java", "class A {}"),
                        new PlantedFault("agent/src/main/resources/tax.bin", ""),
                        new PlantedFault("docproc/docproc/test.py", "kind = 'ch-zh-tax'\n")),
                List.of());
    }

    private static PlantedFault java(String code) {
        return new PlantedFault("agent/src/main/java/docvault/agent/A.java", code + "\n");
    }

    @Test
    void otherWordsAndPlacesAreNoFault() {
        Repository repository =
                Repository.empty()
                        .with(
                                "agent/src/main/java/docvault/agent/A.java",
                                "// The tax pack\nclass A { PatternSyntaxException syntax; }\n")
                        .with(
                                "vault-service/build.gradle.kts",
                                "dependencies { runtimeOnly(project(\":pack-ch-zh-tax\")) }\n")
                        .with("pack-ch-zh-tax/src/main/java/docvault/A.java", "class Tax {}\n");

        assertEquals(List.of(), check(repository));
    }

    private static boolean isCore(String path) {
        String module = path.split("/", 2)[0];
        return module.equals("docproc")
                || (Modules.TABLE.containsKey(module) && !NOT_CORE.contains(module));
    }

    private static List<Finding> check(Repository repository) {
        List<String> core =
                repository.paths().stream()
                        .filter(NoPackInCoreTest::isCore)
                        .filter(path -> !GRADLE.matcher(path).matches())
                        .toList();
        List<Finding> findings = new ArrayList<>();
        for (String path : core) {
            if (WORD.matcher(path).find()) {
                findings.add(new Finding(path, 1, "a word of the pack in the path"));
            }
        }
        List<String> texts =
                repository.pathsEndingWith(TEXT).stream().filter(core::contains).toList();
        findings.addAll(repository.find(WORD, texts));
        return findings;
    }
}
