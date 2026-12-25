package docvault.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.crypto.StreamMemoryProgram.Use;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** 50 MB in an own Java with 64 MB of heap. The memory does not grow with the content. */
class StreamMemoryTest {

    /** The program prints some short lines. The content is 50 MB. */
    private static final long FEW_BYTES = 65_536;

    private static final Pattern WRITTEN = Pattern.compile("written: (\\d+)");

    @TempDir Path folder;

    private record Result(int code, String output) {

        long written() {
            Matcher line = WRITTEN.matcher(output);
            assertTrue(line.find(), output);
            return Long.parseLong(line.group(1));
        }
    }

    @Test
    void a50MbStreamNeedsLittleMemory() throws IOException, InterruptedException {
        Result result = run(Use.DROP);

        assertEquals(0, result.code(), result.output());
        assertTrue(result.output().contains("complete: true"), result.output());
        assertTrue(result.output().contains("size: 52428800"), result.output());
        assertTrue(result.output().contains("same: true"), result.output());
    }

    /** Shows that the test above can fail. */
    @Test
    void theSmallHeapDoesNotHoldTheContent() throws IOException, InterruptedException {
        Result result = run(Use.KEEP_ALL);

        assertNotEquals(0, result.code(), result.output());
        assertTrue(result.output().contains("OutOfMemoryError"), result.output());
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void noByteGoesToTheDisk() throws IOException, InterruptedException {
        Result result = run(Use.DROP);
        assertTrue(result.written() < FEW_BYTES, result.output());

        Result planted = run(Use.WRITE_A_FILE);
        assertTrue(planted.written() >= StreamMemoryProgram.SIZE, planted.output());
    }

    private Result run(Use use) throws IOException, InterruptedException {
        Path output = folder.resolve("TEST-" + use + ".txt");
        List<String> command =
                List.of(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Xmx64m",
                        "-XX:-UsePerfData",
                        "-cp",
                        System.getProperty("java.class.path"),
                        StreamMemoryProgram.class.getName(),
                        use.name(),
                        folder.toString());
        // nosemgrep: command-injection-process-builder a test starts our own class without a shell
        ProcessBuilder builder = new ProcessBuilder(command);
        Process process = builder.redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(2, TimeUnit.MINUTES), "the program does not end");
        } finally {
            process.destroyForcibly();
        }
        return new Result(process.exitValue(), Files.readString(output));
    }
}
