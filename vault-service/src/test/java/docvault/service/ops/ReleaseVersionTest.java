package docvault.service.ops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.service.log.LogLines;
import io.vertx.core.json.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReleaseVersionTest {

    private static final Duration INTERVAL = Duration.ofSeconds(10);

    private record TestConfig(Optional<Path> versionFile, String defaultText, Duration readEvery)
            implements ReleaseConfig {}

    @TempDir Path folder;

    private Path file;
    private ReleaseVersion release;
    private long nanoTime = -1;

    @BeforeEach
    void makeRelease() {
        file = folder.resolve("version");
        release = release(Optional.of(file));
    }

    @Test
    void aChangedFileShowsTheNewVersionAfterTheInterval() throws IOException {
        Files.writeString(file, "0.0.1\n");
        assertEquals("0.0.1", release.current());

        Files.writeString(file, "0.10.0");
        nanoTime += INTERVAL.toNanos() - 1;
        assertEquals("0.0.1", release.current());
        nanoTime += 1;
        assertEquals("0.10.0", release.current());
    }

    @Test
    void withoutAFileTheAnswerIsTheDefaultText() throws IOException {
        assertEquals("TEST-default", release(Optional.empty()).current());
        assertEquals("TEST-default", release.current());

        Files.writeString(file, "0.0.1");
        assertEquals("0.0.1", later());
        Files.delete(file);
        assertEquals("TEST-default", later());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "\n",
                "CANARY-version",
                "0.0",
                "v0.0.1",
                "0.0.1-CANARY",
                "0.0.01",
                " 0.0.1",
                "0.0.1\n\n",
                "0.0.1\n0.0.2",
                "0.0.1\0",
                "0.0.1234567"
            })
    void aFileWithAnotherFormGivesACodeAndKeepsTheOldVersion(String text) throws IOException {
        Files.writeString(file, "0.0.1");
        release.current();
        Files.writeString(file, text);

        List<JsonObject> lines =
                LogLines.of(
                        () -> {
                            assertEquals("0.0.1", later());
                            assertEquals("0.0.1", later());
                        });

        assertOneCode("release_file_not_valid", lines);
    }

    @Test
    void aFileThatIsTooLargeIsNotRead() throws IOException {
        Files.writeString(file, "0.0.1" + "\n".repeat(1_000_000));

        assertOneCode("release_file_not_valid", LogLines.of(release::current));
        assertEquals("TEST-default", later());
    }

    @Test
    void aFolderInThePlaceOfTheFileGivesACode() throws IOException {
        Files.createDirectory(file);

        assertOneCode("release_file_unreadable", LogLines.of(release::current));
    }

    @Test
    void theSameFaultIsWrittenAgainAfterAGoodFile() throws IOException {
        Files.writeString(file, "TEST-");
        assertEquals(1, LogLines.of(this::later).size());
        Files.writeString(file, "0.0.1");
        assertEquals(0, LogLines.of(this::later).size());
        Files.writeString(file, "TEST-");
        assertEquals(1, LogLines.of(this::later).size());
    }

    private static void assertOneCode(String code, List<JsonObject> lines) {
        assertEquals(1, lines.size(), lines::toString);
        JsonObject line = lines.getFirst();
        assertEquals("release_file_refused", line.getString("event"));
        assertEquals(code, line.getString("failureCode"));
        assertFalse(line.encode().contains("CANARY"), line::encode);
    }

    private String later() {
        nanoTime += INTERVAL.toNanos();
        return release.current();
    }

    private ReleaseVersion release(Optional<Path> path) {
        return new ReleaseVersion(new TestConfig(path, "TEST-default", INTERVAL), () -> nanoTime);
    }
}
