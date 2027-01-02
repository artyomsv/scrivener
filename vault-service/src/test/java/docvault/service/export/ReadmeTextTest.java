package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.accesslog.AccessAction;
import docvault.service.accesslog.LockReason;
import docvault.service.document.KeptOriginal.Reason;
import docvault.service.export.ExportInfo.PartInfo;
import docvault.service.export.Inventory.Skipped;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** T-DOC-21: the words of an export in German and English (docs/spec/05, section 18.2). */
@Covers("FR-09")
class ReadmeTextTest {

    private static final ExportInfo INFO =
            new ExportInfo(
                    1,
                    "0.0.1",
                    Instant.EPOCH,
                    List.of(new PartInfo(1, 0, 0, null, null), new PartInfo(2, 0, 0, null, null)),
                    11,
                    13,
                    List.of(new Skipped(1, new UUID(0, 1), null, "deleted")));

    private static byte[] readme() {
        return ReadmeText.of(INFO).pieces().getFirst();
    }

    private static String text() {
        return new String(readme(), StandardCharsets.UTF_8);
    }

    /** The old Notepad of Windows needs both. */
    @Test
    void theTextHasAByteOrderMarkAndTheLineEndsOfWindows() {
        assertArrayEquals(
                new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, Arrays.copyOf(readme(), 3));
        String withoutEnds = text().replace("\r\n", "");
        assertFalse(withoutEnds.contains("\n") || withoutEnds.contains("\r"));
        assertTrue(text().contains("verschlüsselt"));
    }

    @Test
    void bothLanguagesHaveTheNumbers() {
        for (String line :
                List.of(
                        "Teile (ZIP-Dateien) dieses Exports:  2",
                        "Originale in allen Teilen:           11",
                        "Uploads ohne Original:               1",
                        "Dokumente in der Tabelle:            13",
                        "Parts (ZIP files) of this export:    2",
                        "Originals in all parts:              11",
                        "Uploads without an original:         1",
                        "Documents in the table:              13",
                        "Stand 1970-01-01 00:00 (UTC)",
                        "as of 1970-01-01 00:00 (UTC)")) {
            assertTrue(text().contains(line), line);
        }
        assertEquals(2, count("0.0.1"));
        for (String place :
                List.of("{version}", "{time}", "{parts}", "{missing}", "{windows}", "{mac}")) {
            assertFalse(text().contains(place), place);
        }
    }

    /** Each file name and each reason is in both languages. */
    @Test
    void theTextExplainsEachFileAndEachReason() {
        Stream<String> names =
                Stream.concat(
                        TestZip.FIRST_FILES.stream().skip(1),
                        Stream.of("SHA256SUMS", "missing.csv", "checked", "unclear", "differs"));
        Stream<String> reasons = Arrays.stream(Reason.values()).map(Reason::toString);
        Stream.concat(names, reasons).forEach(word -> assertTrue(count(word) >= 2, word));
    }

    private static int count(String word) {
        return text().split(Pattern.quote(word), -1).length - 1;
    }

    /**
     * The commands of the text, as a person runs them: a good file, a changed one and a lost one.
     */
    @Test
    void theCommandsFindADamagedFile(@TempDir Path folder) throws Exception {
        String name = ExportFileName.pathOf(1, "TEST-Prämie [1]  \uD83D\uDCC4.pdf");
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        try (PartZip zip = new PartZip(target)) {
            ReadmeText.of(INFO).writeTo(zip);
            new ReadyFile(name, List.of("TEST".getBytes(StandardCharsets.UTF_8))).writeTo(zip);
            zip.finish();
        }
        assertEquals("", UnzipTool.checked(target.toByteArray(), folder));
        List<String> windows = List.of("pwsh", "-NoProfile", "-Command", ReadmeText.WINDOWS);
        List<String> mac = List.of(ReadmeText.MAC.split(" "));
        assertEquals(2, count(ReadmeText.WINDOWS));
        assertEquals(2, count(ReadmeText.MAC));

        assertEquals(
                List.of("OK    README.txt", "OK    " + name), UnzipTool.lines(folder, windows));
        assertEquals(List.of("README.txt: OK", name + ": OK"), UnzipTool.lines(folder, mac));

        Files.writeString(folder.resolve(name), "TESt");
        assertTrue(UnzipTool.lines(folder, windows).contains("WRONG " + name));
        assertTrue(UnzipTool.lines(folder, mac).contains(name + ": FAILED"));
        Files.delete(folder.resolve(name));
        assertTrue(UnzipTool.lines(folder, windows).contains("WRONG " + name));
    }

    /** Else a new action has no words, and the part breaks. */
    @Test
    void eachActionAndEachReasonOfTheLogHasItsWords() {
        assertEquals(names(AccessAction.values()), names(LogText.values()));
        assertEquals(names(LockReason.values()), names(LockText.values()));
    }

    private static List<String> names(Enum<?>... values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
