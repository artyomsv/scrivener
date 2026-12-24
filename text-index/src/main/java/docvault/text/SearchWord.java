package docvault.text;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The alternatives of one word or phrase, with the weights of part 05, section 16.1. */
final class SearchWord {

    /** A row of terms in one kind of field. */
    record Alternative(IndexField field, List<SearchToken> row, float weight) {}

    private static final float EXACT = 8f;
    private static final float OTHER_FORM = 4f;
    private static final float PART = 1f;
    private static final float PART_OF_STEM = 0.5f;

    /** A shorter word is searched only as it is. */
    private static final int MIN_LENGTH = 3;

    private static final int MIN_STEM_FOR_PARTS = 5;

    private static final Pattern LETTER = Pattern.compile("\\p{L}");
    private static final Pattern LETTER_OR_NUMBER = Pattern.compile("[\\p{L}\\p{N}]");

    private final TextAnalyzer analyzer;
    private final String text;
    private final List<SearchToken> words;

    private SearchWord(TextAnalyzer analyzer, String text) {
        this.analyzer = analyzer;
        this.text = text;
        this.words = read(IndexField.WORD);
    }

    /** Empty, if the text has only signs. */
    static List<Alternative> ofPhrase(TextAnalyzer analyzer, String text) {
        SearchWord phrase = new SearchWord(analyzer, text);
        return phrase.words.isEmpty() ? List.of() : List.of(phrase.exact());
    }

    /** Empty, if the text has only signs. */
    static List<Alternative> ofWord(TextAnalyzer analyzer, String text) {
        SearchWord word = new SearchWord(analyzer, text);
        return word.words.isEmpty() ? List.of() : word.alternatives();
    }

    private List<Alternative> alternatives() {
        List<Alternative> alternatives = new ArrayList<>();
        alternatives.add(exact());
        List<SearchToken> numbers = read(IndexField.NUMBER);
        if (numbers.size() == 1 && isWholeWord(numbers.getFirst())) {
            alternatives.add(new Alternative(IndexField.NUMBER, numbers, EXACT));
        }
        List<SearchToken> stems = read(IndexField.STEM);
        int length = words.stream().mapToInt(word -> word.length(text)).sum();
        if (length >= MIN_LENGTH && LETTER.matcher(text).find()) {
            alternatives.add(new Alternative(IndexField.STEM, stems, OTHER_FORM));
        }
        if (allHave(words, MIN_LENGTH)) {
            alternatives.add(new Alternative(IndexField.PART, pieces(words), PART));
        }
        if (allHave(stems, MIN_STEM_FOR_PARTS)) {
            alternatives.add(new Alternative(IndexField.PART, pieces(stems), PART_OF_STEM));
        }
        return alternatives;
    }

    private Alternative exact() {
        return new Alternative(IndexField.WORD, words, EXACT);
    }

    /** {@code a-100} holds a number, but it is not one. */
    private boolean isWholeWord(SearchToken number) {
        String around = text.substring(0, number.start()) + text.substring(number.end());
        return !LETTER_OR_NUMBER.matcher(around).find();
    }

    private boolean allHave(List<SearchToken> tokens, int length) {
        return tokens.stream().allMatch(token -> token.length(text) >= length);
    }

    /** The same row as the chain {@code part}: next piece + 1, next word + 2. */
    private static List<SearchToken> pieces(List<SearchToken> words) {
        List<SearchToken> pieces = new ArrayList<>();
        int position = 0;
        for (SearchToken word : words) {
            int[] letters = Fold.fold(word.term()).text().codePoints().toArray();
            for (int i = 0; i + PartFilter.PIECE_LENGTH <= letters.length; i++) {
                String piece = new String(letters, i, PartFilter.PIECE_LENGTH);
                pieces.add(new SearchToken(piece, position, word.start(), word.end()));
                position++;
            }
            position++;
        }
        return pieces;
    }

    private List<SearchToken> read(IndexField field) {
        return SearchToken.read(analyzer, field, text);
    }
}
