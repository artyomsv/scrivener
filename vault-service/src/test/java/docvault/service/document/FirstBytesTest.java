package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.UploadContentV1.MediaType;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The type of a file by its first bytes. In the texts, each sign is one byte. */
@Covers("NFR-24")
class FirstBytesTest {

    private static final String JPEG = "\u00FF\u00D8\u00FF";
    private static final String PNG = "\u0089PNG\r\n\u001A\n";

    @Test
    void aPermittedFileHasItsType() {
        assertType(MediaType.PDF, "%PDF-");
        assertType(MediaType.PDF, "TEST-\n%PDF-1.7");
        assertType(MediaType.JPEG, JPEG);
        assertType(MediaType.JPEG, JPEG + "TEST-%PDF-");
        assertType(MediaType.PNG, PNG);
        assertType(MediaType.PNG, PNG + "TEST-%PDF-");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "TEST-",
                "%PDF",
                "%pdf-1.7",
                "\u00FF\u00D8",
                "TEST-" + JPEG,
                "\u0089PNG\r\n\u001A",
                "\u0089PNG\n\u001A\n",
                "TEST-" + PNG,
                "GIF89a",
                "MZTEST-",
                "PK\u0003\u0004TEST-",
                "\u0000\u0000\u0000\u0018ftypheic"
            })
    void anotherFileHasNone(String first) {
        assertEquals(Optional.empty(), typeOf(first));
    }

    private static void assertType(MediaType type, String first) {
        assertEquals(Optional.of(type), typeOf(first));
    }

    private static Optional<MediaType> typeOf(String first) {
        return FirstBytes.typeOf(first.getBytes(StandardCharsets.ISO_8859_1));
    }
}
