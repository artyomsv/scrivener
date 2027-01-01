package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.pack.chzhtax.UiTexts;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** T-PAC-08: the texts of the questions about a year (docs/spec/07, section 9.3). */
@Covers({"FR-66", "NFR-65"})
class FindingTextsTest {

    private static final String MISSING = FindingRules.PREFIX + "missing_";

    /** They ask for a paper of the year before. */
    private static final Set<String> OF_THE_YEAR_BEFORE = Set.of("last_return", "last_decision");

    /** What follows the name of the section. None of them says that a paper is missing. */
    private static final Map<String, Map<String, String>> SENTENCES =
            Map.of(
                    "de",
                    Map.of(
                            "higher_",
                            "Diese Summe ist viel höher als im Jahr davor. Stimmt das?",
                            "lower_",
                            "Diese Summe ist viel tiefer als im Jahr davor. Stimmt das?",
                            "new_",
                            "Es gibt eine Summe für dieses Steuerjahr, aber keine für das Jahr"
                                    + " davor. Stimmt das, oder fehlt etwas?",
                            "gone_",
                            "Es gibt eine Summe für das Jahr davor, aber keine für dieses"
                                    + " Steuerjahr. Stimmt das, oder fehlt etwas?"),
                    "en",
                    Map.of(
                            "higher_",
                            "this sum is much higher than in the year before. Is that right?",
                            "lower_",
                            "this sum is much lower than in the year before. Is that right?",
                            "new_",
                            "there is a sum for this tax year, but none for the year before. Is"
                                    + " that right, or is something missing?",
                            "gone_",
                            "there is a sum for the year before, but none for this tax year. Is"
                                    + " that right, or is something missing?"));

    /** A question, never advice, and no word about a saving. */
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

    /**
     * The sentence says which year has the sum. The paper can be there without the amount, so it
     * does not say that a paper is missing.
     */
    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void aQuestionAboutASumIsItsSectionAndOneFixedSentence(String language) throws IOException {
        Map<String, String> texts = UiTexts.read(language);

        for (OverviewRow row : OverviewRow.ALL) {
            String section = texts.get("ch-zh-tax.ov." + row.id());
            SENTENCES
                    .get(language)
                    .forEach((key, sentence) ->
                            assertEquals(
                                    section + ": " + sentence,
                                    texts.get(FindingRules.PREFIX + key + row.id())));
        }
    }

    /**
     * With two of them last year and one paper this year, the answer "yes" would hide the other
     * paper. "The same" can be read also if the paper of last year names no issuer.
     */
    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void aQuestionOfARowPerIssuerAsksForThisIssuer(String language) throws IOException {
        Pattern issuer =
                Pattern.compile(
                        language.equals("de")
                                ? "von (?:diesem Arbeitgeber|dieser Bank"
                                        + "|demselben (?:Anbieter|Kreditgeber)"
                                        + "|derselben Versicherung)"
                                : "from (?:this (?:employer|bank)"
                                        + "|the same (?:provider|lender|insurer))");
        Map<String, String> texts = UiTexts.read(language);
        List<ChecklistRow> rows =
                ChecklistRow.ALL.stream().filter(ChecklistRow::hasIssuers).toList();

        assertFalse(rows.isEmpty());
        assertEquals(
                List.of(),
                rows.stream()
                        .map(row -> texts.get(MISSING + row.id()))
                        .filter(text -> !issuer.matcher(text).find())
                        .toList());
    }

    /** The papers of a tax year come in the year after it, so "this year" alone is not clear. */
    @ParameterizedTest
    @ValueSource(strings = {"de", "en"})
    void aQuestionForAPaperNamesTheTaxYear(String language) throws IOException {
        String year = language.equals("de") ? "dieses Steuerjahr" : "this tax year";
        Map<String, String> texts = UiTexts.read(language);

        assertEquals(
                List.of(),
                ChecklistRow.ALL.stream()
                        .filter(row -> !OF_THE_YEAR_BEFORE.contains(row.id()))
                        .map(row -> texts.get(MISSING + row.id()))
                        .filter(text -> !text.contains(year))
                        .toList());
    }
}
