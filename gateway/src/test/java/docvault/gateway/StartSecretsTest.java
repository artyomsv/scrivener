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
        assertEquals(TestUnit.TOKEN, StartSecrets.fromFiles(folder).jobToken());
    }

    @Test
    void theTextOfTheObjectHoldsNoSecret() throws Exception {
        assertFalse(unit.secrets().toString().contains("CANARY-"));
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

            StartRefusedException refused =
                    assertThrows(StartRefusedException.class, () -> StartSecrets.fromFiles(folder));
            assertEquals(name, refused.value());
        }
    }

    private void writeFiles() throws Exception {
        Files.writeString(folder.resolve(StartSecrets.JOB_TOKEN), TestUnit.TOKEN);
        Files.write(folder.resolve(StartSecrets.KEY_STORE), unit.keyStore());
        Files.writeString(folder.resolve(StartSecrets.KEY_STORE_PASSWORD), unit.password());
    }

    private static StartSecrets read(String text) throws StartRefusedException {
        return StartSecrets.fromText(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static String refused(String text) {
        return assertThrows(StartRefusedException.class, () -> read(text)).value();
    }
}
