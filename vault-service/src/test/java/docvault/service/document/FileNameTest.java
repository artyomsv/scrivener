package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What is left of the name of a file (docs/spec/05, section 3.3). */
@Covers("FR-20")
class FileNameTest {

    @ParameterizedTest
    @CsvSource({
        "TEST-letter.pdf, TEST-letter.pdf",
        "TEST-a b (1).PDF, TEST-a b (1).PDF",
        "/TEST-home/TEST-user/TEST-letter.pdf, TEST-letter.pdf",
        "C:\\TEST-user\\TEST-letter.pdf, TEST-letter.pdf",
        "TEST-a/TEST-b\\TEST-letter.pdf, TEST-letter.pdf",
        "../../TEST-letter.pdf, TEST-letter.pdf"
    })
    void onlyTheTextAfterTheLastFolderStays(String sent, String clean) {
        assertEquals(clean, FileName.clean(sent));
    }

    /** With the second one, a page would show "TEST-fdp.exe" as "TEST-exe.pdf". */
    @Test
    void signsThatNobodySeesGo() {
        assertEquals("TEST-ab.pdf", FileName.clean("TEST-a\r\n\t\0\u007f\u0085b.pdf"));
        assertEquals("TEST-fdp.exe", FileName.clean("TEST-\u202efdp.exe\u202c"));
        assertEquals(
                "TEST-ab",
                FileName.clean("TEST-a\u061c\u200e\u200f\u202a\u2066\u2069\u2028\u2029b"));
        assertEquals("TEST-ab", FileName.clean("TEST-a\u200b\u200c\u200d\u2060\ufeff\u00adb"));
        assertEquals("TEST-ab", FileName.clean("TEST-a\udb40\udc41b"));
        assertEquals("TEST-a b", FileName.clean("TEST-a\u202fb\u00a0"));
        assertEquals("TEST-ab", FileName.clean("TEST-a\ud83db"));
        assertEquals("TEST-\ud83d\ude00", FileName.clean("TEST-\ud83d\ude00"));
    }

    /** Also when a removed sign stood between the letter and its mark. */
    @Test
    void aLetterAndItsMarkAreOneSign() {
        assertEquals("TEST-\u00e4.pdf", FileName.clean("TEST-a\u0308.pdf"));
        assertEquals("TEST-\u00e4.pdf", FileName.clean("TEST-a\u200e\u0308.pdf"));
    }

    @ParameterizedTest
    @CsvSource({
        "''",
        "' '",
        "/",
        "TEST-folder/",
        "'\t'",
        "'\u202e'",
        "'\u00a0\u202f\u3000'",
        "'\u200b'",
        "'\ufeff \u200d'",
        ".",
        "..",
        "TEST-folder/..",
        "' .\u200b. '"
    })
    void anEmptyNameStaysEmpty(String sent) {
        assertEquals("", FileName.clean(sent));
    }

    /** L23 counts whole signs, so no sign is cut into halves. */
    @Test
    void aLongNameIsCut() {
        String sign = "\ud83d\ude00";

        assertEquals(sign.repeat(200), FileName.clean(sign.repeat(200)));
        assertEquals(sign.repeat(200), FileName.clean(sign.repeat(201)));
        assertEquals("a".repeat(199), FileName.clean("a".repeat(199) + " b"));
    }

    @ParameterizedTest
    @CsvSource({
        "TEST-letter.pdf, TEST-letter",
        "TEST-a.b.pdf, TEST-a.b",
        "TEST-letter .pdf, TEST-letter",
        "TEST-letter, TEST-letter",
        ".pdf, .pdf",
        "'', ''"
    })
    void aDocumentHasTheNameWithoutTheEnding(String name, String document) {
        assertEquals(document, FileName.withoutEnding(name));
    }
}
