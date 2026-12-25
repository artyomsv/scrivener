package docvault.pack.chzhtax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.AgentDef;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.ExtractionDef;
import docvault.pack.api.SplitDef;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * T-PAC-10: a changed instruction has a new version. Each stored value and answer names the
 * version, so one version must always mean the same text.
 *
 * <p>The list has one line for each version: kind, version and SHA-256. After a change, raise the
 * version in the code and add the line that the failed test shows. Never change an old line.
 */
@Covers({"FR-23", "FR-60"})
class InstructionVersionsTest {

    private static final Path LIST =
            Path.of("src", "test", "resources", "instruction-versions.txt");

    private static final ZurichTaxPack PACK = new ZurichTaxPack();

    @Test
    void eachTextIsTheOneOfItsVersion() throws IOException {
        // The last line of a kind is the version of today.
        Map<String, String> newest = new LinkedHashMap<>();
        lines().forEach(line -> newest.put(line.substring(0, line.indexOf(' ')), line));

        assertEquals(
                List.of(split(PACK.split()), reading(readings()), analyst(PACK.agent(2026))),
                List.copyOf(newest.values()));
    }

    @Test
    void noVersionIsThereTwice() throws IOException {
        List<String> versions =
                lines().stream().map(line -> line.substring(0, line.lastIndexOf(' '))).toList();

        assertEquals(versions, versions.stream().distinct().toList());
    }

    @Test
    void allReadingsHaveOneVersion() {
        Set<String> versions =
                readings().values().stream()
                        .map(ExtractionDef::instructionsVersion)
                        .collect(Collectors.toSet());

        assertEquals(1, versions.size());
    }

    /** The planted faults: one more character, with the old version. */
    @Test
    void aChangedTextWithTheOldVersionIsFound() {
        SplitDef split = PACK.split();
        AgentDef analyst = PACK.agent(2026);

        assertNotEquals(
                split(split),
                split(new SplitDef(split.instructionsVersion(), split.instructions() + ".")));
        assertNotEquals(
                analyst(analyst),
                analyst(
                        new AgentDef(
                                analyst.instructionsVersion(),
                                analyst.instructions() + ".",
                                analyst.jurisdictions())));
    }

    @Test
    void aChangeInOneReadingIsFound() {
        Set<String> different = new HashSet<>();
        different.add(reading(readings()));
        for (int change = 0; change < 3; change++) {
            Map<String, ExtractionDef> changed = readings();
            String type = changed.keySet().iterator().next();
            ExtractionDef old = changed.get(type);
            changed.put(
                    type,
                    new ExtractionDef(
                            old.instructionsVersion(),
                            old.instructions() + (change == 0 ? "." : ""),
                            old.answerSchemaJson() + (change == 1 ? " " : ""),
                            change == 2));
            different.add(reading(changed));
        }

        assertEquals(4, different.size());
    }

    private static List<String> lines() throws IOException {
        return Files.readAllLines(LIST).stream().filter(line -> !line.startsWith("#")).toList();
    }

    private static Map<String, ExtractionDef> readings() {
        Map<String, ExtractionDef> readings = new LinkedHashMap<>();
        for (DocumentTypeDef type : PACK.documentTypes()) {
            PACK.extraction(type.id()).ifPresent(reading -> readings.put(type.id(), reading));
        }
        return readings;
    }

    private static String split(SplitDef split) {
        return line("split", split.instructionsVersion(), split.toString());
    }

    private static String reading(Map<String, ExtractionDef> readings) {
        String version = readings.values().iterator().next().instructionsVersion();
        return line("reading", version, readings.toString());
    }

    private static String analyst(AgentDef analyst) {
        return line("analyst", analyst.instructionsVersion(), analyst.toString());
    }

    private static String line(String kind, String version, String content) {
        try {
            byte[] hash =
                    MessageDigest.getInstance("SHA-256")
                            .digest(content.getBytes(StandardCharsets.UTF_8));
            return kind + " " + version + " " + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
