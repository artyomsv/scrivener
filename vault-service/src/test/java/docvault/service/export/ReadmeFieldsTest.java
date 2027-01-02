package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.service.document.DocumentContentV1;
import docvault.service.document.UploadContentV1;
import docvault.service.period.PeriodContentV1;
import docvault.service.vault.UnlockMethodContentV1;
import docvault.service.vault.VaultContentV1;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * T-DOC-21: README.txt has a word for each field of the records, or somebody decided that it needs
 * none (docs/spec/05, section 18.2).
 */
@Covers("FR-09")
class ReadmeFieldsTest {

    /**
     * A person reads this before the deletion of the account. A new field of one of these records
     * makes the test red: the text says where it is, or that it is not in the export.
     */
    @Test
    void theTextNamesEachFieldOfTheVault() {
        assertNamed(
                VaultContentV1.class,
                Map.of(
                        "name", List.of("der Name und der Ort Ihres Tresors"),
                        "jurisdiction", List.of("the name and the place of your vault"),
                        "persons", List.of("die Liste der Personen", "the list of persons")));
        assertNamed(
                VaultContentV1.Person.class,
                Map.of(
                        "personId", List.of("\"record\" ist die ID", "\"record\" is the ID"),
                        "name", List.of("der Personen mit Name", "of persons with name"),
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
                        "keyNumber", List.of("die Nummer auf dem Blatt", "number on the sheet")));
    }

    @Test
    void theTextNamesEachFieldOfADocument() {
        List<String> row = List.of("eine Zeile für jedes Dokument", "one row for each document");
        List<String> pages = List.of("Sind die Seiten leer", "If the pages are empty");
        assertNamed(
                DocumentContentV1.class,
                Map.ofEntries(
                        Map.entry("uploadId", List.of()),
                        Map.entry("firstPage", pages),
                        Map.entry("lastPage", pages),
                        Map.entry("name", List.of("Haben Sie das Dokument umbenannt")),
                        Map.entry("namedByPerson", List.of()),
                        Map.entry("type", List.of("oder eines Typs", "or of a type")),
                        Map.entry("year", row),
                        Map.entry("person", List.of("Namen einer Person", "name of a person")),
                        Map.entry("issuer", row),
                        Map.entry("personText", row),
                        Map.entry("documentDate", row),
                        Map.entry("duplicate", List.of("dasselbe Papier", "the same paper")),
                        Map.entry("packId", List.of()),
                        Map.entry("packVersion", List.of())));
        assertNamed(
                DocumentContentV1.Attribute.class,
                Map.of(
                        "value", List.of("Ist eine Angabe leer", "If a property is empty"),
                        "state", List.of("Der Stand einer Angabe:", "The state of a property:"),
                        "place", List.of("die Stellen auf den Seiten", "the places on the pages"),
                        "differs", List.of("der neuere Wert, wenn", "the newer value, when")));
        assertNamed(
                DocumentContentV1.Duplicate.class,
                Map.of(
                        "kind", List.of(),
                        "otherDocumentId", List.of("das zuerst da war", "that was there first"),
                        "decision", List.of("dazu entschieden haben", "you decided about it"),
                        "decidedAt", List.of("Alle Zeiten sind UTC", "All times are UTC")));
    }

    @Test
    void theTextNamesEachFieldOfAnUpload() {
        List<String> file = List.of("genau so, wie Sie sie hochgeladen haben", "as you uploaded");
        List<String> reading =
                List.of(
                        "wie weit das Lesen eines Uploads ist",
                        "ob es nicht gelungen ist",
                        "how far the reading of an upload is",
                        "if it failed");
        assertNamed(
                UploadContentV1.class,
                Map.ofEntries(
                        Map.entry("name", List.of("ganze alte Name", "whole old name")),
                        Map.entry("mediaType", file),
                        Map.entry("trueBytes", file),
                        Map.entry("sha256", List.of("die Prüfsumme", "the checksum")),
                        Map.entry("objectId", List.of()),
                        Map.entry("readingState", reading),
                        Map.entry("pageCount", file),
                        Map.entry("pages", file),
                        Map.entry("problem", reading),
                        Map.entry(
                                "unreadablePages",
                                List.of(
                                        "welche Seiten niemand lesen konnte",
                                        "which pages nobody could read")),
                        Map.entry("statement", List.of("gelesene Text", "text that was read")),
                        Map.entry("jobIds", List.of())));
    }

    /** What only the app needs has no word. */
    private static void assertNamed(Class<?> content, Map<String, List<String>> words) {
        Set<String> fields =
                Arrays.stream(content.getRecordComponents())
                        .map(RecordComponent::getName)
                        .collect(Collectors.toSet());
        assertEquals(fields, words.keySet());
        words.values().stream().flatMap(List::stream).forEach(ReadmeTextTest::assertSaid);
    }
}
