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
import docvault.service.period.PeriodContentV1;
import docvault.service.vault.UnlockMethodContentV1;
import docvault.service.vault.VaultContentV1;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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

    /**
     * A person reads this before the deletion of the account. A new field of one of these records
     * makes the test red: it goes into the export, or the text says that it is not there.
     */
    @Test
    void theTextNamesEachFieldThatIsNotInTheExport() {
        assertNamed(
                VaultContentV1.class,
                Map.of(
                        "name", List.of("der Name und der Ort Ihres Tresors"),
                        "jurisdiction", List.of("the name and the place of your vault"),
                        "persons", List.of("die Liste der Personen", "the list of persons")));
        assertNamed(
                VaultContentV1.Person.class,
                Map.of(
                        "personId", List.of(),
                        "name", List.of("nur der Name einer Person", "only the name of a person"),
                        "role", List.of("mit Name, Rolle und", "with name, role and"),
                        "birthYear", List.of("und Geburtsjahr", "and birth year")));
        assertNamed(
                PeriodContentV1.class,
                Map.of(
                        "year", List.of("die Jahre, die Sie angelegt", "the years that you added"),
                        "packId", List.of(),
                        "notNeeded", List.of("als nicht nötig markiert", "marked there as not")));
        assertNamed(
                UnlockMethodContentV1.class,
                Map.of(
                        "label", List.of("die Sie Ihren Schlüsseln", "that you gave to your keys"),
                        "keyNumber", List.of()));
    }

    /** IDs of the app and the number of a printed sheet need no word. */
    private static void assertNamed(Class<?> content, Map<String, List<String>> words) {
        Set<String> fields =
                Arrays.stream(content.getRecordComponents())
                        .map(RecordComponent::getName)
                        .collect(Collectors.toSet());
        assertEquals(fields, words.keySet());
        words.values().stream().flatMap(List::stream).forEach(ReadmeTextTest::assertSaid);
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
                        "ob zwei Dokumente dasselbe Papier sind",
                        "if two documents are the same paper")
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
    private static void assertSaid(String words) {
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
