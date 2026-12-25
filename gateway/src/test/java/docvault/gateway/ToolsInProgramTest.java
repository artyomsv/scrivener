package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;

/** T-GTW-02: the installed program has the tool definitions of job-contract and no others. */
@Covers("NFR-27")
class ToolsInProgramTest {

    private static final String FILE = "contract/v1/tools.json";

    private static final Path SOURCE = Path.of("..", "job-contract", "src", "main", "resources");

    @Test
    void theProgramHasTheFileOfJobContractOnce() throws IOException {
        List<byte[]> found = new ArrayList<>();
        Path program = Path.of(System.getProperty("docvault.gateway.program"));
        Path libraries = program.resolveSibling("..").resolve("lib").normalize();
        try (DirectoryStream<Path> jars = Files.newDirectoryStream(libraries, "*.jar")) {
            for (Path jar : jars) {
                found.addAll(toolFiles(jar));
            }
        }

        assertEquals(1, found.size());
        assertArrayEquals(Files.readAllBytes(SOURCE.resolve(FILE)), found.getFirst());
    }

    /** The gateway writes them without white space. */
    @Test
    void eachDefinitionIsTheOneOfTheFile() throws IOException {
        AiToolDefinitions definitions = AiToolDefinitions.load();
        String written =
                Stream.of(AiTool.values())
                        .map(definitions::of)
                        .collect(Collectors.joining(",", "[", "]"));
        String file = Files.readString(SOURCE.resolve(FILE), StandardCharsets.UTF_8);

        assertEquals(file.replaceAll("\\s", ""), written.replaceAll("\\s", ""));
    }

    private static List<byte[]> toolFiles(Path jar) throws IOException {
        List<byte[]> found = new ArrayList<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (ZipEntry entry : zip.stream().toList()) {
                if (entry.getName().endsWith("tools.json")) {
                    try (InputStream file = zip.getInputStream(entry)) {
                        found.add(file.readAllBytes());
                    }
                }
            }
        }
        return found;
    }
}
