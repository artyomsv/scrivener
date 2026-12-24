package docvault.arch;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** T-ARC-16: each module with tests has one tier. Without a tier, no task of CI runs its tests. */
class TestTierRuleTest extends ArchitectureTest {

    private static final Pattern TEST_FILE =
            Pattern.compile("([^/]+)/src/test/(?:java|kotlin)/.+\\.(?:java|kt)");

    private static final Pattern TIER =
            Pattern.compile("\\b(?:fast|services|kubernetes|stack)\\s*\\(\\s*\\)");

    @Override
    Rule rule() {
        return new Rule(
                "T-ARC-16",
                TestTierRuleTest::check,
                List.of(
                        new PlantedFault(
                                "TEST-module/src/test/java/docvault/test/ATest.java",
                                "class ATest {}\n"),
                        fault("plugins { id(\"docvault.java-base\") }\n"),
                        fault("plugins { id(\"docvault.test-tier\") }\n"),
                        fault("testTier { fast() }\n"),
                        fault(
                                "plugins { id(\"docvault.test-tier\") }\n"
                                        + "// testTier { fast() }\n"),
                        fault(
                                "plugins { id(\"docvault.test-tier\") }\n"
                                        + "testTier { fast(); services() }\n")),
                List.of(
                        new Allowed(
                                "build-logic/build.gradle.kts",
                                "names no tier",
                                "It makes the tiers, so it cannot use them. CI starts its tests"
                                        + " with :build-logic:check")));
    }

    /** This module always has tests, so its Gradle file is a good place for a fault. */
    private static PlantedFault fault(String text) {
        return new PlantedFault("arch/build.gradle.kts", text);
    }

    private static List<Finding> check(Repository repository) {
        Map<String, String> firstTests = new TreeMap<>();
        for (String path : repository.paths()) {
            Matcher test = TEST_FILE.matcher(path);
            if (test.matches()) {
                firstTests.putIfAbsent(test.group(1), path);
            }
        }
        List<Finding> findings = new ArrayList<>();
        firstTests.forEach((module, test) -> {
            String file = module + "/build.gradle.kts";
            if (!repository.has(file)) {
                findings.add(new Finding(test, 1, "a test without " + file));
            } else if (!hasOneTier(repository.code(file))) {
                findings.add(new Finding(file, 1, "has tests, but names no tier or two"));
            }
        });
        return findings;
    }

    private static boolean hasOneTier(String code) {
        return code.contains("\"docvault.test-tier\"")
                && code.contains("testTier")
                && TIER.matcher(code).results().count() == 1;
    }
}
