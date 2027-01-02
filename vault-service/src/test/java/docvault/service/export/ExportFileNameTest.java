package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-DOC-15: the names of the files in an export. */
@Covers("FR-09")
class ExportFileNameTest {

    @ParameterizedTest
    @CsvSource({
        "1, TEST-letter.pdf, 00001_TEST-letter.pdf",
        "99999, TEST-letter.pdf, 99999_TEST-letter.pdf",
        "100000, TEST-letter.pdf, 100000_TEST-letter.pdf",
        "2, TEST-Übersicht für 1970.pdf, 00002_TEST-Übersicht für 1970.pdf",
        "2, TEST-\uD83D\uDE00.pdf, 00002_TEST-\uD83D\uDE00.pdf",
        "3, .TEST-hidden, 00003_.TEST-hidden",
    })
    void aGoodNameStaysAsItIs(int number, String name, String expected) {
        assertEquals(expected, ExportFileName.of(number, name));
    }

    /** Each forbidden sign of the specification, and signs that nobody sees. */
    static List<String> forbiddenSigns() {
        return List.of(
                "/", "\\", ":", "*", "?", "\"", "<", ">", "|", "\0", "\t", "\n", "\r", "\u001B",
                "\u007F", "\u0085", "\u200B", "\u2028", "\u2029", "\u202E", "\uD800");
    }

    @ParameterizedTest
    @MethodSource("forbiddenSigns")
    void aForbiddenSignIsReplaced(String sign) {
        assertEquals("00001_TEST-_a.pdf", ExportFileName.of(1, "TEST-" + sign + "a.pdf"));
    }

    @Test
    void aPathStaysInTheFolder() {
        assertEquals("00001_.._.._TEST-a.pdf", ExportFileName.of(1, "../..\\TEST-a.pdf"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEST-a.", "TEST-a ", "TEST-a. . .."})
    void dotsAndSpacesAtTheEndGo(String name) {
        assertEquals("00001_TEST-a", ExportFileName.of(1, name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "...", ". ."})
    void aNameWithoutContentGetsOne(String name) {
        assertEquals("00001_file", ExportFileName.of(1, name));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "CON",
                "PRN",
                "AUX",
                "NUL",
                "CONIN$",
                "CONOUT$",
                "COM1",
                "COM2",
                "COM3",
                "COM4",
                "COM5",
                "COM6",
                "COM7",
                "COM8",
                "COM9",
                "COM\u00B9",
                "COM\u00B2",
                "COM\u00B3",
                "LPT1",
                "LPT2",
                "LPT3",
                "LPT4",
                "LPT5",
                "LPT6",
                "LPT7",
                "LPT8",
                "LPT9",
                "LPT\u00B9",
                "LPT\u00B2",
                "LPT\u00B3",
                "con",
                "Nul.pdf",
                "NUL .pdf",
                "nul.tar.gz",
                "COM1. "
            })
    void aReservedNameGetsASignInFront(String name) {
        String start = "00001_";

        assertEquals('_', ExportFileName.of(1, name).charAt(start.length()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONTRACT.pdf", "COM10", "COM", "TEST-CON", "NUL-TEST.pdf"})
    void aNameThatOnlyLooksReservedStays(String name) {
        assertEquals("00001_" + name, ExportFileName.of(1, name));
    }

    @Test
    void aLongNameIsCutAndKeepsItsEnding() {
        String name = ExportFileName.of(1, "TEST-" + "a".repeat(291) + ".pdf");

        assertEquals("00001_TEST-" + "a".repeat(85) + ".pdf", name);
        assertEquals(100, name.length());
    }

    @ParameterizedTest
    @CsvSource({"94, 100", "95, 100", "300, 100", "93, 99"})
    void theWholeNameHasAtMost100Characters(int length, int expected) {
        assertEquals(expected, ExportFileName.of(1, "a".repeat(length)).length());
    }

    /** A long text after the last dot is no ending. */
    @Test
    void aLongEndingIsCutToo() {
        assertEquals(
                "00001_TEST." + "a".repeat(89), ExportFileName.of(1, "TEST." + "a".repeat(295)));
    }

    @Test
    void theCutLeavesNoSpaceAtTheEnd() {
        assertEquals(
                "00001_" + "a".repeat(90),
                ExportFileName.of(1, "a".repeat(90) + " ".repeat(9) + "b"));
    }

    @Test
    void theCutNeverDividesACharacter() {
        String name = ExportFileName.of(1, "a" + "\uD83D\uDE00".repeat(100));

        assertEquals("00001_a" + "\uD83D\uDE00".repeat(46), name);
        assertEquals(
                name, new String(name.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
    }

    /** 94 signs with three bytes each have 282 bytes. A name of 255 bytes is the longest one. */
    @ParameterizedTest
    @CsvSource({"中, 83", "ü, 94", "a, 94", "\uD83D\uDE00, 47"})
    void aNameHasAtMost255Bytes(String sign, int most) {
        assertEquals("00001_" + sign.repeat(most), ExportFileName.of(1, sign.repeat(200)));
    }

    /** Linux refuses a longer name. Then no hash finds its file. */
    @Test
    void theLongestNamesCanBeUnpacked(@TempDir Path folder) throws Exception {
        List<String> paths =
                List.of(
                        ExportFileName.pathOf(1, "中".repeat(200) + ".pdf"),
                        ExportFileName.pathOf(2, "\uD83D\uDE00".repeat(200) + ".pdf"),
                        ExportFileName.pathOf(3, "TEST-" + "a".repeat(200)));
        ByteArrayOutputStream target = new ByteArrayOutputStream();
        try (PartZip zip = new PartZip(target)) {
            for (String path : paths) {
                zip.begin(path);
                zip.end();
            }
            zip.finish();
        }

        assertEquals("", UnzipTool.checked(target.toByteArray(), folder));
        for (String path : paths) {
            assertTrue(Files.exists(folder.resolve(path)), path);
        }
        assertEquals(253, paths.getFirst().substring(10).getBytes(StandardCharsets.UTF_8).length);
    }

    @Test
    void theFirstNumberIsOne() {
        assertThrows(IllegalArgumentException.class, () -> ExportFileName.of(0, "TEST-a.pdf"));
    }
}
