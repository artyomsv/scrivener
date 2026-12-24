package docvault.text;

import docvault.text.SearchWord.Alternative;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the places of a search in a text that Lucene found (part 05, section 16.3). It uses the
 * same alternatives as the query and the same chains as the index.
 */
public final class HitFinder {

    /** The first ones in the text are kept. */
    public static final int MAX_PLACES = 50;

    private final TextAnalyzer analyzer;
    private final List<Alternative> wanted;

    /**
     * Reads the text of a person by the same rules as {@link SearchQueryBuilder#build}.
     *
     * @throws SearchTextRefused if the text has no word or is above L25
     */
    public HitFinder(TextAnalyzer analyzer, String typed) {
        this.analyzer = analyzer;
        List<List<Alternative>> groups = new SearchQueryBuilder(analyzer).groups(typed);
        this.wanted = groups.stream().flatMap(List::stream).toList();
    }

    /** The places in the order of the text, without overlap. Empty, if nothing is found. */
    public List<TextSpan> find(String text) {
        Map<IndexField, List<SearchToken>> chains = new EnumMap<>(IndexField.class);
        List<TextSpan> places = new ArrayList<>();
        for (Alternative alternative : wanted) {
            List<SearchToken> tokens =
                    chains.computeIfAbsent(alternative.field(), field -> read(field, text));
            for (int first = 0; first < tokens.size(); first++) {
                addRow(tokens, first, alternative.row(), places);
            }
        }
        return joinOverlapping(places);
    }

    /**
     * The text around the first place, with all places that are in it.
     *
     * @param places the result of {@link #find} for this text, not empty
     */
    public static Snippet snippet(String text, List<TextSpan> places) {
        return SnippetCutter.cut(text, places);
    }

    private List<SearchToken> read(IndexField field, String text) {
        List<SearchToken> tokens = SearchToken.read(analyzer, field, text);
        return field == IndexField.PART ? withOwnPlaces(tokens, text) : tokens;
    }

    /** The chain gives each piece the place of its full word. Here it gets its own place. */
    private static List<SearchToken> withOwnPlaces(List<SearchToken> pieces, String text) {
        MappedText joined = LineJoin.join(text);
        List<SearchToken> placed = new ArrayList<>(pieces.size());
        MappedText word = null;
        int wordStart = 0;
        int next = 0;
        SearchToken before = null;
        for (SearchToken piece : pieces) {
            if (before == null || before.start() != piece.start()) {
                wordStart = joined.position(piece.start());
                int wordEnd = joined.position(piece.end());
                word = Fold.fold(joined.text().substring(wordStart, wordEnd));
                next = 0;
            }
            int end = word.text().offsetByCodePoints(next, PartFilter.PIECE_LENGTH);
            TextSpan inWord = word.original(next, end);
            TextSpan place = joined.original(wordStart + inWord.start(), wordStart + inWord.end());
            placed.add(piece.withPlace(place));
            next = word.text().offsetByCodePoints(next, 1);
            before = piece;
        }
        return placed;
    }

    /** Adds the places of the row if it starts at this token, as a phrase query of Lucene does. */
    private static void addRow(
            List<SearchToken> tokens, int first, List<SearchToken> row, List<TextSpan> places) {
        int shift = tokens.get(first).position() - row.getFirst().position();
        int next = first;
        List<TextSpan> found = new ArrayList<>();
        for (SearchToken wantedToken : row) {
            int position = wantedToken.position() + shift;
            while (next < tokens.size() && tokens.get(next).position() < position) {
                next++;
            }
            if (next == tokens.size() || !tokens.get(next).isAt(position, wantedToken.term())) {
                return;
            }
            found.add(tokens.get(next).place());
        }
        places.addAll(found);
    }

    /** The pieces of a word part overlap, so they become one place here. */
    private static List<TextSpan> joinOverlapping(List<TextSpan> places) {
        places.sort(Comparator.comparingInt(TextSpan::start));
        List<TextSpan> apart = new ArrayList<>();
        for (TextSpan place : places) {
            if (!apart.isEmpty() && place.start() < apart.getLast().end()) {
                TextSpan last = apart.removeLast();
                int end = Math.max(last.end(), place.end());
                apart.add(new TextSpan(last.start(), end - last.start()));
            } else if (apart.size() < MAX_PLACES) {
                apart.add(place);
            } else {
                break;
            }
        }
        return List.copyOf(apart);
    }
}
