package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.text.SearchTextRefused.Reason;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.DisjunctionMaxQuery;
import org.apache.lucene.search.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Weights and limits of part 05, section 16.1. */
class SearchQueryBuilderTest {

    private final TextAnalyzer analyzer = new TextAnalyzer();
    private final SearchQueryBuilder builder = new SearchQueryBuilder(analyzer);

    @AfterEach
    void close() {
        analyzer.close();
    }

    @Test
    void aWordHasAllAlternatives() {
        assertEquals(
                Set.of(
                        "word:\"betreuungen\" 8.0",
                        "stem:\"betreuung\" 4.0",
                        "part:\"bet etr tre reu euu uun ung nge gen\" 1.0",
                        "part:\"bet etr tre reu euu uun ung\" 0.5"),
                pageAlternatives("Betreuungen"));
    }

    @Test
    void aShortStemHasNoParts() {
        assertEquals(
                Set.of("word:\"test\" 8.0", "stem:\"test\" 4.0", "part:\"tes est\" 1.0"),
                pageAlternatives("TEST"));
    }

    @Test
    void aWordWithTwoCharactersIsSearchedOnlyAsItIs() {
        assertEquals(Set.of("word:\"ab\" 8.0"), pageAlternatives("ab"));
        assertEquals(Set.of("word:\"ab\" 8.0"), pageAlternatives("(ab)"));
        assertEquals(Set.of("word:\"oel\" 8.0"), pageAlternatives("öl"));
    }

    @Test
    void aNumberHasItsNormalForm() {
        assertEquals(Set.of("word:\"10\" 8.0", "number:\"10\" 8.0"), pageAlternatives("10"));
        assertEquals(
                Set.of("word:\"0,01\" 8.0", "number:\"0.01\" 8.0", "part:\"0,0 ,01\" 1.0"),
                pageAlternatives("0,01"));
    }

    @Test
    void aPhraseIsOnlyOnWord() {
        assertEquals(Set.of("word:\"test beitraege\" 8.0"), pageAlternatives("\"TEST Beiträge\""));
    }

    @Test
    void nameAndIssuerHaveDoubleWeight() {
        assertEquals(
                Set.of("word:\"ab\" 8.0", "name_word:\"ab\" 16.0", "issuer_word:\"ab\" 16.0"),
                alternatives("ab"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t\n", "\"\"", "\" \"", "\"", "&", "+ - * \"!\"", "\u00AD"})
    void aTextWithoutAWordIsRefused(String text) {
        assertEquals(Reason.REQUIRED, refusal(text).reason());
        assertEquals("required", refusal(text).reason().code());
    }

    @Test
    void elevenWordsAreTooLong() {
        assertEquals(10, groups("a b c d e f g h i j"));
        assertEquals(10, groups("a & b c d e f g h i j"));
        assertEquals(Reason.TOO_LONG, refusal("a b c d e f g h i j k").reason());
        assertEquals("too_long", refusal("a b c d e f g h i j k").reason().code());
    }

    @Test
    void theWordsOfAPhraseCount() {
        assertEquals(2, groups("a \"b c d e f g h i j\""));
        assertEquals(Reason.TOO_LONG, refusal("a \"b c d e f g h i j k\"").reason());
    }

    @Test
    void moreThan200CharactersAreTooLong() {
        assertEquals(1, groups("a".repeat(200)));
        assertEquals(1, groups("  " + "a".repeat(200) + " "));
        assertEquals(1, groups("a\u0308".repeat(200)));
        assertEquals(Reason.TOO_LONG, refusal("a".repeat(201)).reason());
    }

    @Test
    void theRefusalDoesNotHoldTheText() {
        SearchTextRefused refusal = refusal("CANARY-1 ".repeat(11));

        assertFalse(refusal.toString().contains("CANARY"));
    }

    @Test
    void thePartsOfASearchDoNotShowTheText() {
        String parts = SearchText.cut("CANARY-1 \"CANARY-2\"").toString();
        String tokens = SearchToken.read(analyzer, IndexField.WORD, "CANARY-1").toString();

        assertEquals("[Part[8 characters], Part[8 characters]]", parts);
        assertFalse(tokens.toLowerCase(Locale.ROOT).contains("canary"), tokens);
    }

    private SearchTextRefused refusal(String text) {
        return assertThrows(SearchTextRefused.class, () -> builder.build(text));
    }

    private int groups(String text) {
        return ((BooleanQuery) builder.build(text)).clauses().size();
    }

    private Set<String> pageAlternatives(String text) {
        return alternatives(text).stream()
                .filter(alternative -> !alternative.startsWith("name_"))
                .filter(alternative -> !alternative.startsWith("issuer_"))
                .collect(Collectors.toSet());
    }

    /** The alternatives of the only group. Lucene keeps them in no order. */
    private Set<String> alternatives(String text) {
        List<BooleanClause> clauses = ((BooleanQuery) builder.build(text)).clauses();
        assertEquals(1, clauses.size());
        assertEquals(BooleanClause.Occur.MUST, clauses.getFirst().occur());
        Set<String> alternatives = new HashSet<>();
        for (Query query : ((DisjunctionMaxQuery) clauses.getFirst().query()).getDisjuncts()) {
            BoostQuery weighted = (BoostQuery) query;
            alternatives.add(weighted.getQuery() + " " + weighted.getBoost());
        }
        return alternatives;
    }
}
