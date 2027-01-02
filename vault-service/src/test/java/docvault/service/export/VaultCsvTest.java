package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.service.document.DocumentContentV1.Duplicate.Decision;
import docvault.service.document.DocumentContentV1.Duplicate.Kind;
import docvault.service.export.VaultFile.Copy;
import docvault.service.export.VaultFile.KeyEntry;
import docvault.service.export.VaultFile.NewerValue;
import docvault.service.export.VaultFile.PersonEntry;
import docvault.service.export.VaultFile.SamePaper;
import docvault.service.export.VaultFile.VaultEntry;
import docvault.service.vault.MethodKind;
import docvault.service.vault.MethodState;
import docvault.service.vault.VaultContentV1.Role;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** T-DOC-21: the words and the rows of data/vault.csv (docs/spec/05, section 18.2). */
@Covers("FR-09")
class VaultCsvTest {

    private static final UUID ID = new UUID(0, 1);
    private static final UUID GONE = new UUID(0, 2);

    private static VaultFile file(
            List<PersonEntry> persons,
            List<KeyEntry> keys,
            List<NewerValue> newer,
            List<SamePaper> same) {
        return new VaultFile(
                1,
                Instant.EPOCH,
                new VaultEntry(ID, "=1+1", null, null),
                persons,
                List.of(),
                keys,
                newer,
                same);
    }

    private static List<Map<String, String>> rows(VaultFile file) {
        String text =
                VaultTable.of(file, List.of()).pieces().stream()
                        .map(piece -> new String(piece, StandardCharsets.UTF_8))
                        .collect(Collectors.joining());
        return CsvRows.of(text.replace("\uFEFF", ""));
    }

    @Test
    void aTextThatASpreadsheetCouldRunIsOnlyAText() {
        VaultFile file = file(List.of(), List.of(), List.of(), List.of());

        assertEquals("'=1+1", rows(file).getFirst().get("value"));
        assertEquals("", rows(file).get(1).get("value"));
    }

    /** Else two roles or two kinds of a key look like the same. */
    @Test
    void eachCodeHasItsOwnWordsInBothLanguages() {
        List<PersonEntry> persons =
                Arrays.stream(Role.values())
                        .map(role -> new PersonEntry(ID, "TEST-person", role, null, null))
                        .toList();
        List<KeyEntry> keys =
                Arrays.stream(MethodKind.values())
                        .flatMap(kind ->
                                Stream.of(MethodState.ACTIVE, MethodState.ENROLLED)
                                        .map(state ->
                                                new KeyEntry(
                                                        ID,
                                                        kind,
                                                        state,
                                                        null,
                                                        null,
                                                        Instant.EPOCH,
                                                        null)))
                        .toList();
        List<NewerValue> newer =
                Stream.of("type", "year", "person", "issuer", "document_date")
                        .map(name -> new NewerValue(ID, name, "checked", "TEST-value", null))
                        .toList();
        List<Copy> copies =
                Stream.of(null, Decision.SAME, Decision.DIFFERENT)
                        .map(decision -> new Copy(ID, Kind.SAME_FILE, decision, null))
                        .toList();

        List<Map<String, String>> rows =
                rows(file(persons, keys, newer, List.of(new SamePaper(GONE, copies))));

        for (String language : List.of("text_de", "text_en")) {
            List<String> words = rows.stream().map(row -> row.get(language)).toList();
            assertEquals(2 + 4 + 4 + 5 + 3, words.size());
            assertEquals(words.size(), words.stream().distinct().count(), words::toString);
            assertFalse(words.contains(""), words::toString);
        }
    }

    /** The first paper is gone or does not open, so its ID stands there. */
    @Test
    void aPaperWithoutANameIsItsId() {
        Copy copy = new Copy(ID, Kind.SAME_FILE, null, null);
        List<SamePaper> papers = List.of(new SamePaper(GONE, List.of(copy)));

        Map<String, String> row = rows(file(List.of(), List.of(), List.of(), papers)).getLast();

        assertEquals(GONE.toString(), row.get("value"));
        assertEquals(GONE.toString(), row.get("value_id"));
    }

    /** Neither opens the vault, and a person does not need to know how far the app was. */
    @Test
    void aKeyThatIsNotActiveIsNotSetUp() {
        for (MethodKind kind : MethodKind.values()) {
            VaultWords untested = VaultWords.of(kind, MethodState.UNTESTED);
            assertEquals(VaultWords.of(kind, MethodState.ENROLLED), untested);
            assertTrue(untested.german().endsWith("nicht fertig eingerichtet"));
            assertTrue(untested.english().endsWith("not set up to the end"));
        }
    }

    /** They hold the name of the family, and a log line is easily written. */
    @Test
    void noTextOfTheFileShowsItsContent() {
        PersonEntry person = new PersonEntry(ID, "TEST-person", Role.CHILD, 1970, null);
        VaultFile file = file(List.of(person), List.of(), List.of(), List.of());

        assertEquals("VaultFile[]", file.toString());
        assertEquals("PersonEntry[" + ID + "]", person.toString());
        assertTrue(rows(file).toString().contains("TEST-person"));
    }
}
