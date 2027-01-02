package docvault.gradle;

import static docvault.gradle.TestBuild.outcome;
import static org.gradle.testkit.runner.TaskOutcome.FAILED;
import static org.gradle.testkit.runner.TaskOutcome.FROM_CACHE;
import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TestTierTest {

    private static final String TEST_FILE = "src/test/java/docvault/sample/SampleTest.java";

    private static final String PASSING_TEST =
            """
            package docvault.sample;

            import static org.junit.jupiter.api.Assertions.assertEquals;

            import org.junit.jupiter.api.Test;

            class SampleTest {
                @Test
                void passes() {
                    assertEquals(5, "TEST-".length());
                }
            }
            """;

    @TempDir Path folder;

    @Test
    void anUnchangedFastTestRunsOnce() {
        TestBuild build = module("fast()").write(TEST_FILE, PASSING_TEST);

        BuildResult first = build.run("check", "--build-cache");
        BuildResult second = build.run("testFast", "--build-cache");
        BuildResult afterClean = build.run("clean", "testFast", "--build-cache");

        assertEquals(SUCCESS, outcome(first, ":testFast"));
        assertTrue(Files.isRegularFile(build.file("build/reports/tests/testFast/index.html")));
        assertEquals(UP_TO_DATE, outcome(second, ":testFast"));
        assertEquals(FROM_CACHE, outcome(afterClean, ":testFast"));
    }

    @ParameterizedTest
    @CsvSource({
        "services(), testServices",
        "kubernetes(), testKubernetes",
        "stack(), testStack",
    })
    void aTierWithOutsideNeedsAlwaysRunsAgain(String tier, String task) {
        TestBuild build = module(tier).write(TEST_FILE, PASSING_TEST);

        BuildResult first = build.run(task, "--build-cache");
        BuildResult second = build.run(task, "--build-cache");
        BuildResult afterClean = build.run("clean", task, "--build-cache");

        assertEquals(SUCCESS, outcome(first, ":" + task));
        assertTrue(Files.isDirectory(build.file("build/reports/tests/" + task)));
        assertEquals(SUCCESS, outcome(second, ":" + task));
        assertEquals(SUCCESS, outcome(afterClean, ":" + task));
    }

    @Test
    void theLogNamesEachTestWithContainersBeforeItRuns() {
        BuildResult result =
                module("services()").write(TEST_FILE, PASSING_TEST).run("testServices");

        assertTrue(
                result.getOutput().contains("SampleTest > passes() STARTED"), result.getOutput());
    }

    @Test
    void theLogNamesEachFastTestClassOnce() {
        String twice =
                PASSING_TEST
                        .replace("api.Test;", "api.RepeatedTest;")
                        .replace("@Test", "@RepeatedTest(2)");

        String log = module("fast()").write(TEST_FILE, twice).run("testFast").getOutput();

        assertEquals(2, log.split("docvault.sample.SampleTest starts", -1).length, log);
    }

    @ParameterizedTest
    @CsvSource({
        "fast(), testFast",
        "services(), testServices",
        "kubernetes(), testKubernetes",
        "stack(), testStack",
    })
    void aTierWithoutTestsFails(String tier, String task) {
        TestBuild build = module(tier);

        BuildResult withoutFile = build.runAndFail(task);
        assertTrue(withoutFile.getOutput().contains("has no test"), withoutFile.getOutput());

        String withoutTest = PASSING_TEST.replace("    @Test\n", "");
        BuildResult withoutMethod = build.write(TEST_FILE, withoutTest).runAndFail(task);
        assertEquals(FAILED, outcome(withoutMethod, ":" + task), withoutMethod.getOutput());
    }

    @Test
    void aModuleNamesExactlyOneTier() {
        BuildResult none = module("").runAndFail("help");
        BuildResult two = module("fast(); services()").runAndFail("help");

        assertTrue(none.getOutput().contains("names no test tier"), none.getOutput());
        assertTrue(two.getOutput().contains("names two test tiers"), two.getOutput());
    }

    @Test
    void containerTestsOfTwoModulesNeverOverlap() {
        TestBuild build = twoModulesWithOneSlot("services()");

        BuildResult result = build.run("testServices", "--max-workers=4");

        assertEquals(SUCCESS, outcome(result, ":one:testServices"));
        assertEquals(SUCCESS, outcome(result, ":two:testServices"));
    }

    /** Shows that the test above can fail: without the shared slot the same tests do overlap. */
    @Test
    void theSameTestsOverlapInTheFastTier() {
        BuildResult result =
                twoModulesWithOneSlot("fast()")
                        .runAndFail("testFast", "--max-workers=4", "--continue");

        assertTrue(result.getOutput().contains("FileAlreadyExistsException"), result.getOutput());
    }

    private TestBuild module(String tier) {
        return new TestBuild(folder).write("build.gradle.kts", buildFile(tier));
    }

    private static String buildFile(String tier) {
        return """
        plugins {
          id("docvault.java-library")
          id("docvault.test-tier")
        }
        testTier { %s }
        """
                .formatted(tier);
    }

    /** Each module holds the same file for a while and fails if the file is already there. */
    private TestBuild twoModulesWithOneSlot(String tier) {
        TestBuild build = new TestBuild(folder);
        String test =
                """
                package docvault.sample;

                import java.io.IOException;
                import java.net.URI;
                import java.nio.file.Files;
                import java.nio.file.Path;
                import java.time.Duration;
                import org.junit.jupiter.api.Test;

                class SampleTest {
                    @Test
                    void holdsTheSlotAlone() throws IOException, InterruptedException {
                        Path slot = Path.of(URI.create("%s"));
                        Files.createFile(slot);
                        Thread.sleep(Duration.ofSeconds(8));
                        Files.delete(slot);
                    }
                }
                """
                        .formatted(build.file("TEST-slot").toUri());
        build.write(
                "settings.gradle.kts",
                build.read("settings.gradle.kts") + "include(\"one\", \"two\")\n");
        for (String module : new String[] {"one", "two"}) {
            build.write(module + "/build.gradle.kts", buildFile(tier));
            build.write(module + "/" + TEST_FILE, test);
        }
        // Compile first, so that both test tasks can start at the same moment.
        build.run("testClasses");
        return build;
    }
}
