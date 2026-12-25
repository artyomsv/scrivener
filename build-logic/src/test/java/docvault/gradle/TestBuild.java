package docvault.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;

/** A small Gradle build in an own folder. It uses the convention plugins and our catalogue. */
final class TestBuild {

    static final String SAMPLE =
            """
            package docvault.sample;

            public final class Sample {
                private Sample() {}

                public static String text() {
                    return "TEST-";
                }
            }
            """;

    private final Path root;

    TestBuild(Path root) {
        this.root = root;
        write(
                "settings.gradle.kts",
                """
                dependencyResolutionManagement {
                  repositories {
                    System.getenv("DOCVAULT_MAVEN_MIRROR")?.let { maven(it) }
                    mavenCentral()
                  }
                  versionCatalogs { create("libs") { from(files("%s")) } }
                }
                rootProject.name = "TEST-build"
                """
                        .formatted(shared("libs.versions.toml").toString().replace('\\', '/')));
        write(
                "gradle.properties",
                """
                org.gradle.parallel=true
                org.gradle.configuration-cache=true
                org.gradle.jvmargs=-Xmx1g
                """);
        write("gradle/verification-metadata.xml", textOf(shared("verification-metadata.xml")));
    }

    Path file(String path) {
        return root.resolve(path);
    }

    TestBuild write(String path, String text) {
        try {
            Files.createDirectories(file(path).getParent());
            Files.writeString(file(path), text);
            return this;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    String read(String path) {
        return textOf(file(path));
    }

    /** A file from the folder "gradle" of the real build. */
    private static Path shared(String name) {
        return Path.of(System.getProperty("docvault." + name));
    }

    private static String textOf(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    BuildResult run(String... arguments) {
        return runner(arguments).build();
    }

    BuildResult runAndFail(String... arguments) {
        return runner(arguments).buildAndFail();
    }

    static TaskOutcome outcome(BuildResult result, String task) {
        return result.task(task).getOutcome();
    }

    /** The convention plugins demand lock files. A new small build writes them in each run. */
    private GradleRunner runner(String... arguments) {
        return GradleRunner.create()
                .withProjectDir(root.toFile())
                .withPluginClasspath()
                .withArguments(
                        Stream.concat(Stream.of("--write-locks"), Stream.of(arguments)).toList());
    }
}
