package docvault.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
                  repositories { mavenCentral() }
                  versionCatalogs { create("libs") { from(files("%s")) } }
                }
                rootProject.name = "TEST-build"
                """
                        .formatted(System.getProperty("docvault.catalogue").replace('\\', '/')));
        write(
                "gradle.properties",
                """
                org.gradle.parallel=true
                org.gradle.configuration-cache=true
                org.gradle.jvmargs=-Xmx1g
                """);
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
        try {
            return Files.readString(file(path));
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

    private GradleRunner runner(String... arguments) {
        return GradleRunner.create()
                .withProjectDir(root.toFile())
                .withPluginClasspath()
                .withArguments(arguments);
    }
}
