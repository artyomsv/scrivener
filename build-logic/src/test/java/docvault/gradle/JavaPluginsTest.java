package docvault.gradle;

import static docvault.gradle.TestBuild.SAMPLE;
import static docvault.gradle.TestBuild.outcome;
import static org.gradle.testkit.runner.TaskOutcome.FAILED;
import static org.gradle.testkit.runner.TaskOutcome.SUCCESS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.jar.JarFile;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JavaPluginsTest {

    private static final String SAMPLE_FILE = "src/main/java/docvault/sample/Sample.java";

    private static final String PRINTS_ITS_OPTIONS =
            """
            package docvault.sample;

            import java.lang.management.ManagementFactory;

            final class Main {
                private Main() {}

                public static void main(String[] arguments) {
                    System.out.println(
                            ManagementFactory.getRuntimeMXBean().getInputArguments());
                }
            }
            """;

    @TempDir Path folder;

    @Test
    void aCleanFilePassesTheBuild() {
        BuildResult result = library(folder).write(SAMPLE_FILE, SAMPLE).run("build");

        assertEquals(SUCCESS, outcome(result, ":compileJava"));
        assertEquals(SUCCESS, outcome(result, ":spotlessJavaCheck"));
    }

    @Test
    void aWrongFormatStopsTheBuild() {
        String twoSpaces = SAMPLE.replace("    private", "  private");

        BuildResult result = library(folder).write(SAMPLE_FILE, twoSpaces).runAndFail("build");

        assertEquals(FAILED, outcome(result, ":spotlessJavaCheck"));
        assertTrue(result.getOutput().contains("Sample.java"), result.getOutput());
    }

    @Test
    void windowsLineEndsStopTheBuild() {
        String windows = SAMPLE.replace("\n", "\r\n");

        BuildResult result = library(folder).write(SAMPLE_FILE, windows).runAndFail("build");

        assertEquals(FAILED, outcome(result, ":spotlessJavaCheck"));
    }

    @Test
    void aCompilerWarningStopsTheBuild() {
        String rawType = SAMPLE.replace("text()", "text(java.util.List values)");

        BuildResult result = library(folder).write(SAMPLE_FILE, rawType).runAndFail("build");

        assertEquals(FAILED, outcome(result, ":compileJava"));
        assertTrue(result.getOutput().contains("warning: [rawtypes]"), result.getOutput());
        assertTrue(result.getOutput().contains("-Werror"), result.getOutput());
    }

    @Test
    void anErrorProneFindingStopsTheBuild() {
        String forgottenThrow =
                SAMPLE.replace(
                        "return \"TEST-\";",
                        "new IllegalStateException(\"TEST-\");\n        return \"TEST-\";");

        BuildResult result = library(folder).write(SAMPLE_FILE, forgottenThrow).runAndFail("build");

        assertEquals(FAILED, outcome(result, ":compileJava"));
        assertTrue(result.getOutput().contains("[DeadException]"), result.getOutput());
    }

    /**
     * An enforced platform asks for version 0.0.0, as Quarkus does with its versions. This version
     * does not exist, so the build works only when the forced version replaces it.
     */
    @Test
    void aForcedVersionReplacesTheOneOfAnEnforcedPlatform() {
        TestBuild build = new TestBuild(folder);
        String settings = build.read("settings.gradle.kts") + "include(\"platform\")\n";
        build.write("settings.gradle.kts", settings)
                .write(
                        "platform/build.gradle.kts",
                        """
                        plugins { `java-platform` }
                        dependencies { constraints { api("com.google.crypto.tink:tink:0.0.0") } }
                        """)
                .write(
                        "build.gradle.kts",
                        """
                        import docvault.gradle.Forced
                        import docvault.gradle.forceVersions

                        plugins { id("docvault.java-library") }
                        val tink = libs.versions.tink.get()
                        forceVersions(
                          listOf(Forced("com.google.crypto.tink:tink", tink, "TEST-", "1970-01-01"))
                        )
                        dependencies {
                          api(enforcedPlatform(project(":platform")))
                          api("com.google.crypto.tink:tink")
                        }
                        """)
                .write(SAMPLE_FILE, SAMPLE);

        assertEquals(SUCCESS, outcome(build.run("compileJava"), ":compileJava"));

        String locks = build.read("gradle.lockfile");
        assertTrue(locks.contains("com.google.crypto.tink:tink:"), locks);
        assertFalse(locks.contains("com.google.crypto.tink:tink:0.0.0"), locks);
    }

    @Test
    void twoBuildsGiveTheSameJarBytes(@TempDir Path otherFolder) throws IOException {
        Path first = jarWithFilesOf(folder, Instant.EPOCH);
        Path second = jarWithFilesOf(otherFolder, Instant.EPOCH.plusSeconds(86_400));

        try (JarFile jar = new JarFile(first.toFile())) {
            assertNotNull(jar.getEntry("docvault/sample/Sample.class"));
            assertNotNull(jar.getEntry("TEST-text.txt"));
        }
        assertEquals(-1, Files.mismatch(first, second));
    }

    @Test
    void aProgramStartsWithTheFixedOptions() throws IOException, InterruptedException {
        TestBuild build =
                new TestBuild(folder)
                        .write(
                                "build.gradle.kts",
                                """
                                plugins { id("docvault.java-program") }
                                application { mainClass = "docvault.sample.Main" }
                                """)
                        .write("src/main/java/docvault/sample/Main.java", PRINTS_ITS_OPTIONS);
        build.run("installDist");

        Process program =
                new ProcessBuilder(build.file("build/install/TEST-build/bin/TEST-build").toString())
                        .redirectErrorStream(true)
                        .start();
        String output = new String(program.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertEquals(0, program.waitFor(), output);
        for (String option :
                List.of(
                        "-XX:+ExitOnOutOfMemoryError",
                        "-XX:-HeapDumpOnOutOfMemoryError",
                        "-XX:+DisableAttachMechanism",
                        "-XX:-CreateCoredumpOnCrash",
                        "-XX:-UsePerfData",
                        "-XX:ErrorFile=/tmp/java_error.log",
                        "-Djava.io.tmpdir=/tmp")) {
            assertTrue(output.contains(option), () -> option + " is missing in " + output);
        }
    }

    private static TestBuild library(Path folder) {
        return new TestBuild(folder)
                .write("build.gradle.kts", "plugins { id(\"docvault.java-library\") }\n");
    }

    private static Path jarWithFilesOf(Path folder, Instant changed) throws IOException {
        TestBuild build =
                library(folder)
                        .write(SAMPLE_FILE, SAMPLE)
                        .write("src/main/resources/TEST-text.txt", "TEST-\n");
        Files.setLastModifiedTime(
                build.file("src/main/resources/TEST-text.txt"), FileTime.from(changed));
        build.run("jar");
        return build.file("build/libs/TEST-build.jar");
    }
}
