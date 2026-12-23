import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.LowerCaseFilter;
import org.apache.lucene.analysis.TokenFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.Tokenizer;
import org.apache.lucene.analysis.de.GermanLightStemFilter;
import org.apache.lucene.analysis.de.GermanNormalizationFilter;
import org.apache.lucene.analysis.miscellaneous.PerFieldAnalyzerWrapper;
import org.apache.lucene.analysis.pattern.PatternTokenizer;
import org.apache.lucene.analysis.standard.StandardTokenizer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.tokenattributes.PositionIncrementAttribute;

/** The four fields of part 05, section 15. Without the maps back to the old positions. */
final class Fields {
    private static final Pattern LINE_END = Pattern.compile("(?<=\\p{L})-\\n(?=\\p{Ll})(?!(?:und|oder|bzw)\\b)");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:['’]\\d{3})*(?:[.,]\\d+)?");

    private Fields() {}

    static Analyzer analyzer() {
        return new PerFieldAnalyzerWrapper(chain(Fold::new), Map.of(
                "stem", chain(in -> new GermanLightStemFilter(new GermanNormalizationFilter(new LowerCaseFilter(in)))),
                "part", chain(in -> new Pieces(new Fold(in))),
                "number", numbers()));
    }

    private interface Filters {
        TokenStream on(TokenStream in);
    }

    private static Analyzer chain(Filters filters) {
        return new Analyzer() {
            @Override
            protected TokenStreamComponents createComponents(String field) {
                StandardTokenizer cut = new StandardTokenizer();
                cut.setMaxTokenLength(100);
                return new TokenStreamComponents(cut, filters.on(cut));
            }
        };
    }

    private static Analyzer numbers() {
        return new Analyzer() {
            @Override
            protected TokenStreamComponents createComponents(String field) {
                Tokenizer cut = new PatternTokenizer(NUMBER, 0);
                return new TokenStreamComponents(cut, new NormalNumber(cut));
            }
        };
    }

    static String joinLines(String text) {
        return LINE_END.matcher(text).replaceAll("");
    }

    static String fold(String text) {
        String small = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder result = new StringBuilder(small.length() + 4);
        for (int i = 0; i < small.length(); i++) {
            char sign = small.charAt(i);
            switch (sign) {
                case 'ä' -> result.append("ae");
                case 'ö' -> result.append("oe");
                case 'ü' -> result.append("ue");
                case 'ß' -> result.append("ss");
                case '’', '‘', '`', '´' -> result.append('\'');
                default -> result.append(sign < 128 ? sign : Normalizer.normalize(String.valueOf(sign),
                        Normalizer.Form.NFD).charAt(0));
            }
        }
        return result.toString();
    }

    static List<String> terms(Analyzer analyzer, String field, String text) throws IOException {
        List<String> result = new ArrayList<>();
        try (TokenStream stream = analyzer.tokenStream(field, text)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                result.add(term.toString());
            }
            stream.end();
        }
        return result;
    }

    private static final class Fold extends TokenFilter {
        private final CharTermAttribute term = addAttribute(CharTermAttribute.class);

        Fold(TokenStream in) {
            super(in);
        }

        @Override
        public boolean incrementToken() throws IOException {
            if (!input.incrementToken()) {
                return false;
            }
            String folded = fold(term.toString());
            term.setEmpty().append(folded);
            return true;
        }
    }

    private static final class NormalNumber extends TokenFilter {
        private final CharTermAttribute term = addAttribute(CharTermAttribute.class);

        NormalNumber(TokenStream in) {
            super(in);
        }

        @Override
        public boolean incrementToken() throws IOException {
            if (!input.incrementToken()) {
                return false;
            }
            String normal = term.toString().replaceAll("['’]", "").replace(',', '.');
            term.setEmpty().append(normal);
            return true;
        }
    }

    /** Pieces of 3 characters. The next piece has position + 1, a new word has position + 2. */
    private static final class Pieces extends TokenFilter {
        private final CharTermAttribute term = addAttribute(CharTermAttribute.class);
        private final PositionIncrementAttribute step = addAttribute(PositionIncrementAttribute.class);
        private String word = "";
        private int next;

        Pieces(TokenStream in) {
            super(in);
        }

        @Override
        public boolean incrementToken() throws IOException {
            while (next + 3 > word.length()) {
                if (!input.incrementToken()) {
                    return false;
                }
                word = term.toString();
                next = 0;
            }
            clearAttributes();
            term.append(word, next, next + 3);
            step.setPositionIncrement(next == 0 ? 2 : 1);
            next++;
            return true;
        }

        @Override
        public void reset() throws IOException {
            super.reset();
            word = "";
            next = 0;
        }
    }
}
