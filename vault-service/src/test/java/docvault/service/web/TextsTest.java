package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@Covers("NFR-68")
class TextsTest {

    /** Two characters in Java, but one for a person. */
    private static final String SYMBOL = "\uD83D\uDCC4";

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "\n\t "})
    void nothingIsAMissingText(String text) {
        assertEquals(Optional.empty(), Texts.line("name", text));
        assertEquals(Optional.empty(), Texts.note("note", text));
    }

    @Test
    void aTextIsTrimmedAndHasOneSpelling() {
        assertEquals(Optional.of("TEST- \u00FC"), Texts.line("name", " TEST- u\u0308\n"));
    }

    @Test
    void theLimitCountsCharactersAfterTheTrim() {
        assertEquals(
                Optional.of(SYMBOL.repeat(200)),
                Texts.line("name", " " + SYMBOL.repeat(200) + " "));
        assertEquals(Optional.of("a".repeat(4_000)), Texts.note("note", "a".repeat(4_000)));

        assertRefused(FieldCode.TOO_LONG, () -> Texts.line("test", "a".repeat(201)));
        assertRefused(FieldCode.TOO_LONG, () -> Texts.note("test", "a".repeat(4_001)));
    }

    @Test
    void onlyANoteHasLines() {
        assertEquals(Optional.of("TEST-1\nTEST-2"), Texts.note("note", "TEST-1\nTEST-2"));

        assertRefused(FieldCode.WRONG_FORMAT, () -> Texts.line("test", "TEST-1\nTEST-2"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"a\u0000b", "a\tb", "a\rb", "a\u001Bb", "a\u007Fb", "a\u0085b", "a\uD83Db"})
    void aControlCharacterIsRefused(String text) {
        assertRefused(FieldCode.WRONG_FORMAT, () -> Texts.line("test", text));
        assertRefused(FieldCode.WRONG_FORMAT, () -> Texts.note("test", text));
    }

    private static void assertRefused(FieldCode code, Runnable action) {
        Refusal refusal = assertThrows(Refusal.class, action::run);

        assertEquals(List.of(new FieldFault("test", code)), refusal.fields());
    }
}
