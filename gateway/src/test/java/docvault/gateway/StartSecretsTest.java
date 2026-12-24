package docvault.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** T-GTW-08: the secret start values of part 04, section 15.3. */
@Covers("NFR-23")
class StartSecretsTest {

    @TempDir Path folder;

    private TestUnit unit;

    @BeforeEach
    void shareUnit() throws Exception {
        unit = TestUnit.shared();
    }

    @Test
    void bothWaysGiveTheSameToken() throws Exception {
        writeFiles();

        assertEquals(TestUnit.TOKEN, read(unit.startText()).jobToken());
        assertEquals(TestUnit.TOKEN, fromFiles(Optional.empty()).jobToken());
    }

    @Test
    void onlyAUnitBHasTheAiKey() throws Exception {
        writeFiles();
        Path aiFolder = Files.createDirectory(folder.resolve("ai"));
        assertEquals(StartSecrets.AI_KEY, refusedFiles(Optional.of(aiFolder)));

        Files.writeString(aiFolder.resolve(StartSecrets.AI_KEY), AiSample.KEY);

        assertEquals(Optional.of(AiSample.KEY), fromFiles(Optional.of(aiFolder)).aiKey());
        assertEquals(Optional.empty(), fromFiles(Optional.empty()).aiKey());
        String withKey = unit.startTextWithAiKey();
        assertEquals(Optional.of(AiSample.KEY), read(withKey, true).aiKey());
        assertEquals(Optional.empty(), read(unit.startText()).aiKey());
        assertEquals(StartSecrets.STANDARD_INPUT, refused(withKey));
        assertEquals(StartSecrets.STANDARD_INPUT, refused(unit.startText(), true));
    }

    /** A short key would be found and masked in good answers. */
    @Test
    void aWrongAiKeyIsRefused() {
        for (String key : List.of("", "TEST-short-key0", "CANARY-0123456789\\r\\nX-Test: a")) {
            String text = unit.startTextWithAiKey().replace(AiSample.KEY, key);

            assertEquals(StartSecrets.AI_KEY, refused(text, true), key);
        }
    }

    @Test
    void theTextOfTheObjectHoldsNoSecret() throws Exception {
        assertFalse(read(unit.startTextWithAiKey(), true).toString().contains("CANARY-"));
    }

    @Test
    void aWrongFormIsRefused() {
        String good = unit.startText();
        for (String text :
                List.of(
                        "",
                        "CANARY-",
                        "[]",
                        good + "{}",
                        good.substring(0, good.length() - 1),
                        // One value too many, too few, twice, and of another type
                        good.replaceFirst("\\{", "{\"aiKey\":\"CANARY-\","),
                        good.replaceFirst("\"jobToken\":\"[^\"]*\",", ""),
                        good.replaceFirst("\\{", "{\"jobToken\":\"CANARY-\","),
                        good.replaceFirst("\"" + TestUnit.TOKEN + "\"", "0"),
                        good.replaceFirst("\"" + TestUnit.TOKEN + "\"", "null"),
                        good + " ".repeat(64 * 1024))) {
            assertEquals(StartSecrets.STANDARD_INPUT, refused(text), text);
        }
    }

    @Test
    void aWrongValueIsRefused() {
        String good = unit.startText();

        assertEquals(StartSecrets.KEY_STORE, refused(good.replace(unit.password(), "CANARY-")));
        assertEquals(
                StartSecrets.KEY_STORE,
                refused(good.replaceFirst("\"keyStore\":\"", "\"keyStore\":\"?")));
        assertEquals(
                StartSecrets.KEY_STORE,
                refused(good.replaceFirst("\"keyStore\":\"[^\"]*", "\"keyStore\":\"")));
        // A line break in the token would add a header to the calls to the service.
        assertEquals(
                StartSecrets.JOB_TOKEN,
                refused(good.replace(TestUnit.TOKEN, "CANARY-\\r\\nX-Test: a")));
        assertEquals(StartSecrets.JOB_TOKEN, refused(good.replace(TestUnit.TOKEN, "")));
    }

    @Test
    void aMissingFileIsRefused() throws Exception {
        for (String name :
                List.of(
                        StartSecrets.JOB_TOKEN,
                        StartSecrets.KEY_STORE,
                        StartSecrets.KEY_STORE_PASSWORD)) {
            writeFiles();
            Files.delete(folder.resolve(name));

            assertEquals(name, refusedFiles(Optional.empty()));
        }
    }

    private void writeFiles() throws Exception {
        Files.writeString(folder.resolve(StartSecrets.JOB_TOKEN), TestUnit.TOKEN);
        Files.write(folder.resolve(StartSecrets.KEY_STORE), unit.keyStore());
        Files.writeString(folder.resolve(StartSecrets.KEY_STORE_PASSWORD), unit.password());
    }

    private StartSecrets fromFiles(Optional<Path> aiFolder) throws StartRefusedException {
        return StartSecrets.fromFiles(folder, aiFolder);
    }

    private String refusedFiles(Optional<Path> aiFolder) {
        return assertThrows(StartRefusedException.class, () -> fromFiles(aiFolder)).value();
    }

    /** Of a unit A. */
    private static StartSecrets read(String text) throws StartRefusedException {
        return read(text, false);
    }

    private static StartSecrets read(String text, boolean withAi) throws StartRefusedException {
        return StartSecrets.fromText(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), withAi);
    }

    private static String refused(String text) {
        return refused(text, false);
    }

    private static String refused(String text, boolean withAi) {
        return assertThrows(StartRefusedException.class, () -> read(text, withAi)).value();
    }
}
