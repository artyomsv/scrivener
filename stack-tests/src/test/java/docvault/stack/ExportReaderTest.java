package docvault.stack;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.stack.ExportText.Language;
import docvault.stack.ExportedFiles.Sent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * T-DOC-11: a person who has only the ZIP files and their README.txt gets each original back, and
 * notices each fault. {@link ExportReader} is this person. Only this test knows what was uploaded.
 */
@Tag("export")
@Covers("FR-09")
class ExportReaderTest {

    private static ExportRun run;

    @TempDir private Path folder;

    @BeforeAll
    static void exportTheVault() throws Exception {
        run = ExportRun.once();
    }

    @ParameterizedTest
    @EnumSource
    void aPersonWithOnlyTheTextFindsNoProblem(Language language) throws Exception {
        ExportReader reader = ExportReader.read(run.zips(), folder, language);

        assertEquals(List.of(), reader.problems());
        assertEquals(3, reader.text().parts());
        // One file never came. The app knows it, and the text says it.
        assertEquals(1, reader.text().missing());
    }

    /** The file that was deleted after the plan is named, and all others are there. */
    @Test
    void eachOriginalIsThereAsItWasUploaded() throws Exception {
        ExportReader reader = ExportReader.read(run.zips(), folder, Language.ENGLISH);
        List<Sent> kept = new ArrayList<>(run.sent());
        kept.remove(run.deleted());

        assertEquals(
                kept.stream().collect(Collectors.toMap(Sent::number, Sent::hash)),
                reader.originals().entrySet().stream()
                        .collect(
                                Collectors.toMap(
                                        Map.Entry::getKey, one -> reader.hashOf(one.getValue()))));
        assertEquals(Map.of(run.deleted().number(), "deleted"), reader.missing());
    }

    /** The tables name the files as the person did, and each upload has its line in the log. */
    @Test
    void theTablesKnowEachOriginal() throws Exception {
        ExportReader reader = ExportReader.read(run.zips(), folder, Language.GERMAN);

        List<String> names =
                run.sent().stream()
                        .map(Sent::name)
                        .map(name -> name.substring(0, name.length() - ".pdf".length()))
                        .map(name -> name.equals(ExportedFiles.FORMULA) ? "'" + name : name)
                        .toList();
        assertEquals(names, reader.documents().stream().map(row -> row.get("name")).toList());
        for (Map.Entry<Integer, String> original : reader.originals().entrySet()) {
            Map<String, String> row = reader.documents().get(original.getKey() - 1);
            assertEquals(original.getValue(), row.get("part") + "/" + row.get("original"));
        }
        assertEquals(
                run.sent().stream().map(Sent::upload).collect(Collectors.toSet()),
                Set.copyOf(reader.stored()));
    }

    /** One bit of an original. The ZIP still opens, and both the program and the command see it. */
    @Test
    void aChangedByteIsFound() throws Exception {
        Path zips = copy();
        Path part = zips.resolve("export-2.zip");
        byte[] content = Files.readAllBytes(part);
        int place = new String(content, ISO_8859_1).indexOf(ExportedFiles.CONTENT.text());
        assertTrue(place > 0, "the originals are not compressed again");
        content[place] ^= 1;
        Files.write(part, content);

        List<String> problems = problemsOf(zips);

        // The third one is the last line of the command: it counts the wrong files.
        assertEquals(3, problems.size(), problems::toString);
        assertTrue(problems.getFirst().startsWith("2/originals/00002_"), problems::toString);
        assertTrue(
                problems.getFirst().endsWith(" is not as its checksum says"), problems::toString);
        assertTrue(
                problems.get(1).startsWith("the command says for part 2: originals/00002_"),
                problems::toString);
    }

    /** The bytes that came before the line broke, and a file without its last byte. */
    @Test
    void aPartThatIsCutDoesNotOpen() throws Exception {
        Path zips = copy();
        Path last = zips.resolve("export-3.zip");
        byte[] content = Files.readAllBytes(last);
        Files.write(last, Arrays.copyOf(content, content.length - 1));
        assertTrue(problemsOf(zips).contains("export-3.zip does not open"));

        assertTrue(Files.size(run.cut()) > 1_000_000, "the browser got a good piece of the part");
        Files.copy(run.cut(), zips.resolve("export-1.zip"), StandardCopyOption.REPLACE_EXISTING);
        assertEquals(List.of("export-1.zip does not open"), problemsOf(zips));
    }

    @Test
    void aMissingPartIsNoticed() throws Exception {
        Path zips = copy();
        Files.delete(zips.resolve("export-2.zip"));

        List<String> problems = problemsOf(zips);

        assertEquals("export-2.zip is missing", problems.getFirst());
        assertTrue(
                problems.contains("original 2 is in no part and in no missing.csv"),
                problems::toString);
    }

    /** The person locked the vault while most of the part was still in the storage. */
    @Test
    void aPartEndsWellAfterALock() throws Exception {
        assertTrue(run.rest().notSent() > 0, "the lock came in the middle");
        ExportReader reader = ExportReader.read(run.zips(), folder, Language.ENGLISH);

        assertEquals(run.sent().getFirst().hash(), reader.hashOf(reader.originals().get(1)));
    }

    @Test
    void theNextPartNeedsAnUnlock() {
        assertEquals(423, run.whileLocked().status(), run.whileLocked()::text);
        assertTrue(run.whileLocked().text().contains("\"vault_locked\""), run.whileLocked()::text);
        assertEquals(3, run.parts());
    }

    private List<String> problemsOf(Path zips) throws Exception {
        Path target = Files.createTempDirectory(folder, "TEST-read");
        return ExportReader.read(zips, target, Language.ENGLISH).problems();
    }

    private Path copy() throws IOException {
        Path copy = Files.createDirectory(folder.resolve("zips"));
        try (Stream<Path> parts = Files.list(run.zips())) {
            for (Path part : parts.toList()) {
                Files.copy(part, copy.resolve(part.getFileName()));
            }
        }
        return copy;
    }
}
