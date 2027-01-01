package docvault.pack.chzhtax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.chzhtax.rules.ChecklistRules;
import docvault.pack.chzhtax.rules.FindingRules;
import docvault.pack.chzhtax.rules.RuleSets;
import docvault.pack.contract.PackContract;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-08: the texts of this pack in the UI. */
@Covers({"FR-83", "NFR-65"})
class UiTextsTest {

    private static final ZurichTaxPack PACK = new ZurichTaxPack();

    /**
     * With the lines that have no rule and the rows of the checklist: the pack shows them only for
     * some facts. The same holds for the questions about a year.
     */
    private static final Set<String> KEYS =
            Stream.of(
                            PackContract.textKeys(PACK),
                            RuleSets.germanTexts().keySet(),
                            ChecklistRules.nameKeys(),
                            FindingRules.textKeys())
                    .flatMap(Set::stream)
                    .collect(Collectors.toUnmodifiableSet());

    /** Their keys never depend on the facts of a user, so a text without its key is a leftover. */
    private static final Pattern FIXED =
            Pattern.compile(
                    "ch-zh-tax\\.(?:name"
                            + "|(?:type|field|src|sec|line|own|note|step|att|check|ov|find)\\..+)");

    /** A number or letter of the form. The official name below the text still has it. */
    private static final Pattern FORM_NUMBER = Pattern.compile("^(?:[A-G]|\\d+(?:\\.\\d+)?) ");

    /** The tax words of docs/spec/07, section 20. */
    private static final Map<String, String> TAX_WORDS =
            Map.of(
                    "Staatssteuer", "state tax",
                    "Bundessteuer", "federal tax",
                    "Verrechnungssteuer", "withholding tax (Verrechnungssteuer)",
                    "Säule 3a", "pillar 3a",
                    "2. Säule", "pension fund (2nd pillar)",
                    "Berufsauslagen", "job costs",
                    "Selbstbehalt", "own share",
                    "Steuerwert", "tax value",
                    "Nettoeinkommen", "net income (line 21)",
                    "Einschätzungsentscheid", "tax decision");

    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void eachKeyHasAText(String language) throws IOException {
        assertEquals(List.of(), problems(UiTexts.read(language)));
    }

    @Test
    void germanTextIsTheTextOfTheUi() throws IOException {
        assertEquals(List.of(), otherGermanTexts(UiTexts.read("de")));
    }

    /** So no German word of the UI is our own translation. */
    @Test
    void theGermanTextIsTheOfficialName() throws IOException {
        Map<String, String> texts = UiTexts.read("de");

        PACK.documentTypes()
                .forEach(type -> assertEquals(type.originalName(), texts.get(type.nameKey())));
        PACK.fields()
                .forEach(field ->
                        assertEquals(
                                FORM_NUMBER.matcher(field.originalName()).replaceFirst(""),
                                texts.get(field.nameKey())));
    }

    @Test
    void theEnglishTextUsesTheWordsOfTheSpecification() throws IOException {
        String text = SpecTable.read();
        String section = text.substring(text.indexOf("\n## 20. "), text.indexOf("\n## 21. "));
        TAX_WORDS.forEach((german, english) -> {
            assertTrue(section.contains(german), german);
            assertTrue(section.contains(english), english);
        });

        assertEquals(List.of(), otherWords(UiTexts.read("de"), UiTexts.read("en")));
    }

    /** docs/spec/07, section 9.3: a question, never advice, and no word about a saving. */
    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void eachFindingIsAQuestionWithoutASaving(String language) throws IOException {
        Pattern saving = Pattern.compile("CHF|Frank|franc|spar|sav(?:e|ing)|sollt|should|[0-9]{2}");
        Map<String, String> texts = UiTexts.read(language);

        assertEquals(
                List.of(),
                FindingRules.textKeys().stream()
                        .filter(key ->
                                !texts.get(key).endsWith("?")
                                        || saving.matcher(texts.get(key)).find())
                        .sorted()
                        .toList());
    }

    /** The paper can be there without the amount, so the text does not say that it is missing. */
    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void aSumOfOneYearDoesNotSpeakOfAMissingPaper(String language) throws IOException {
        Pattern paper = Pattern.compile("Beleg|paper");
        List<String> texts =
                UiTexts.read(language).entrySet().stream()
                        .filter(text -> text.getKey().startsWith("ch-zh-tax.find.new_or_gone_"))
                        .map(Map.Entry::getValue)
                        .toList();

        assertEquals(12, texts.size());
        assertEquals(List.of(), texts.stream().filter(text -> paper.matcher(text).find()).toList());
    }

    /** The planted faults. */
    @Test
    void aWrongTextIsFound() throws IOException {
        Map<String, String> german = new HashMap<>(UiTexts.read("de"));
        german.remove("ch-zh-tax.type.other");
        german.put("ch-zh-tax.field.salary", " ");
        german.put("ch-zh-tax.field.test_old", "TEST");
        german.put("ch-zh-tax.guide.form_300", "TEST");

        assertEquals(
                List.of(
                        "ch-zh-tax.field.salary has no text",
                        "ch-zh-tax.field.test_old is no key of the pack",
                        "ch-zh-tax.type.other has no text"),
                problems(german));
        assertEquals(List.of("ch-zh-tax.guide.form_300"), otherGermanTexts(german));

        Map<String, String> english = new HashMap<>(UiTexts.read("en"));
        english.put("ch-zh-tax.field.withholding_tax", "Withholding tax");
        assertEquals(
                List.of("ch-zh-tax.field.withholding_tax"),
                otherWords(UiTexts.read("de"), english));
    }

    @Test
    void aLineInAnotherFormIsNotMissed() {
        String frame = "/** TEST */\nexport const de: Record<string, string> = {\n%s};\n";

        assertEquals(
                Map.of("test.a", "TEST"),
                UiTexts.parse(frame.formatted("  \"test.a\":\n    \"TEST\",\n")));
        for (String line : List.of("  \"test.a\": 'TEST',\n", "  \"test.a\": `TEST`,\n")) {
            String file = frame.formatted(line);
            assertThrows(IllegalStateException.class, () -> UiTexts.parse(file), line);
        }
    }

    private static List<String> problems(Map<String, String> texts) {
        Stream<String> missing =
                KEYS.stream()
                        .filter(key -> texts.getOrDefault(key, "").isBlank())
                        .map(key -> key + " has no text");
        Stream<String> leftover =
                texts.keySet().stream()
                        .filter(key -> FIXED.matcher(key).matches() && !KEYS.contains(key))
                        .map(key -> key + " is no key of the pack");
        return Stream.concat(missing, leftover).sorted().toList();
    }

    private static List<String> otherGermanTexts(Map<String, String> texts) {
        return Stream.concat(KEYS.stream(), texts.keySet().stream())
                .distinct()
                .filter(key -> {
                    Optional<String> label = PACK.germanText(key);
                    return label.isPresent() && !label.get().equals(texts.get(key));
                })
                .sorted()
                .toList();
    }

    private static List<String> otherWords(
            Map<String, String> german, Map<String, String> english) {
        return german.keySet().stream()
                .filter(key ->
                        TAX_WORDS.entrySet().stream()
                                .filter(word -> german.get(key).contains(word.getKey()))
                                .anyMatch(word -> !holds(english.get(key), word.getValue())))
                .sorted()
                .toList();
    }

    private static boolean holds(String text, String words) {
        return text != null
                && text.toLowerCase(Locale.ROOT).contains(words.toLowerCase(Locale.ROOT));
    }
}
