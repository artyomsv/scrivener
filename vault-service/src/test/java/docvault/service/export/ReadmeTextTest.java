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
                    17,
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
                        "Einträge, die sich nicht öffnen:     17",
                        "Entries that do not open:            17",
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
                List.of(
                        "{version}",
                        "{time}",
                        "{parts}",
                        "{missing}",
                        "{unopened}",
                        "{windows}",
                        "{mac}")) {
            assertFalse(text().contains(place), place);
        }
    }

    /** Each file name and each reason is in both languages. */
    @Test
    void theTextExplainsEachFileAndEachReason() {
        Stream<String> names =
                Stream.concat(
                        TestZip.FIRST_FILES.stream().skip(1),
                        Stream.of(
                                "SHA256SUMS",
                                "missing.csv",
                                "checked",
                                "unclear",
                                "differs",
                                "\"person_id\"",
                                "\"value_id\""));
        Stream<String> reasons = Arrays.stream(Reason.values()).map(Reason::toString);
        Stream.concat(names, reasons).forEach(word -> assertTrue(count(word) >= 2, word));
    }

    /** What is in the export now is no longer in the list of what is missing. */
    @Test
    void theListOfWhatIsMissingHasOnlyThat() {
        for (String start : List.of("NICHT in diesem Export sind:", "NOT in this export are:")) {
            String list = text().split(start, 2)[1].split("\r\n\r\n", 3)[1];
            assertEquals(4, list.split("(?m)^- ", -1).length - 1, list);
            for (String word : List.of("Person", "person", "Jahre", "years", "Papier", "paper")) {
                assertFalse(list.contains(word), list);
            }
        }
    }

    /** What a person could find out too late. */
    @Test
    void theTextWarnsOfWhatTheNumbersDoNotShow() {
        List.of(
                        "in jedem Teil nach, ob es eine Datei missing.csv gibt, auch wenn die Zahl",
                        "missing.csv in each part, also when the number above is 0",
                        "Alle Teile müssen aus derselben Vorbereitung sein",
                        "All parts must come from the same preparation",
                        "Ein sehr langer Dateiname ist gekürzt",
                        "A very long file name is cut",
                        "steht nur der bisherige Wert",
                        "has only the value from before",
                        "zuerst eine rote Meldung",
                        "first shows a red message",
                        "dann haben Sie gesagt, dass es keine gibt",
                        "you said that there is none",
                        "Ist auch der Stand leer, dann wurde noch nichts gelesen",
                        "If the state is empty too, nothing was read yet",
                        "die Zahl \"Einträge, die sich nicht öffnen\" oben soll 0 sein",
                        "The number \"Entries that do not open\" above should be 0",
                        "ob zwei Dokumente dasselbe Papier sind",
                        "if two documents are the same paper")
                .forEach(ReadmeTextTest::assertSaid);
    }

    /** They are in the record of the vault, so no row and no number names a lost one. */
    @Test
    void theTextSaysThatADamagedVaultTakesThePersonsWithIt() {
        List.of(
                        "nicht betroffen, mit einer Ausnahme: Alle Personen gehören zum Eintrag",
                        "Steht ein Problem bei \"" + VaultWords.VAULT.german() + "\", dann fehlen",
                        "auch die Namen, Rollen und Geburtsjahre aller Personen",
                        "Diese Liste kann zu kurz sein, und die Zahl oben zählt die Personen nicht",
                        "not affected, with one exception: All persons belong to the entry",
                        "If \"" + VaultWords.VAULT.english() + "\" has a problem, the names,",
                        "roles and birth years of all persons are missing too",
                        "This list can be too short, and the number above does not count the"
                                + " persons")
                .forEach(ReadmeTextTest::assertSaid);
    }

    @Test
    void theTextSaysHowTwoEqualNamesAreToldApart() {
        List.of(
                        "Zwei Personen können denselben Namen haben. \"person_id\" sagt, welche",
                        "dann ist \"value_id\" die ID davon",
                        "Kennt die App diesen Namen nicht, dann steht die ID auch in \"value\"",
                        "Two persons can have the same name. \"person_id\" says which one",
                        "\"value_id\" is its ID",
                        "If the app does not know this name, the ID stands in \"value\" too")
                .forEach(ReadmeTextTest::assertSaid);
    }

    /** A person with only the ZIP files needs these words to find each original. */
    @Test
    void theTextSaysHowThePartsAndTheTablesFitTogether() {
        List.of(
                        "Die ZIP-Dateien heissen export-1.zip, export-2.zip und so weiter.",
                        "The ZIP files are called export-1.zip, export-2.zip and so on.",
                        "von 00001 an und ohne Lücke",
                        "from 00001 and without a gap",
                        "die es in keinem Ordner gibt, steht in missing.csv des Teils",
                        "that is in no folder is in missing.csv of its part",
                        "eine Zeile \"" + LogText.UPLOAD_STORED.german() + "\" in \"text_de\"",
                        "a line \"" + LogText.UPLOAD_STORED.english() + "\" in \"text_en\"")
                .forEach(ReadmeTextTest::assertSaid);
    }

    /** A sentence can go over the end of a line. */
    static void assertSaid(String words) {
        assertTrue(text().replaceAll("\\s+", " ").contains(words), words);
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
