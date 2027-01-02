package docvault.service.export;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Opens a part with the programs "unzip" and "sha256sum" of the test machine, as a person does.
 * Else only Java reads what Java wrote.
 */
final class UnzipTool {

    private UnzipTool() {}

    /** Unpacks the ZIP into this folder and checks each hash. Empty when all is well. */
    static String checked(byte[] zip, Path folder) throws IOException, InterruptedException {
        Path file = Files.write(folder.resolve("TEST-part.zip"), zip);
        String fault = run(folder, List.of("unzip", "-qq", file.toString()));
        if (!fault.isEmpty()) {
            return fault;
        }
        return run(folder, List.of("sha256sum", "--check", "--strict", "--quiet", PartZip.SUMS));
    }

    /** Reads each file of the ZIP and writes none. Empty when all is well. */
    static String tested(Path zip) throws IOException, InterruptedException {
        return run(zip.getParent(), List.of("unzip", "-tqq", zip.toString()));
    }

    /** What this program says, whatever its end is. */
    static List<String> lines(Path folder, List<String> command)
            throws IOException, InterruptedException {
        Process process = started(folder, command);
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();
        return output.lines().toList();
    }

    private static String run(Path folder, List<String> command)
            throws IOException, InterruptedException {
        Process process = started(folder, command);
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        return exit == 0 ? "" : command.getFirst() + " ends with " + exit + ": " + output;
    }

    private static Process started(Path folder, List<String> command) throws IOException {
        // nosemgrep: command-injection-process-builder the words are our own, no shell
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(folder.toFile()).redirectErrorStream(true);
        // Else unzip writes a name with an umlaut in another way.
        builder.environment().put("LC_ALL", "C.UTF-8");
        return builder.start();
    }
}
