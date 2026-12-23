package docvault.text;

import org.apache.lucene.analysis.CharFilter;

import java.io.IOException;
import java.io.Reader;
import java.util.function.Function;

/** Gives Lucene a changed text and leads the places of its words back to the original text. */
final class MappedReader extends CharFilter {

    private final Function<String, MappedText> rule;
    private MappedText changed;
    private int next;

    MappedReader(Reader original, Function<String, MappedText> rule) {
        super(original);
        this.rule = rule;
    }

    @Override
    public int read(char[] target, int offset, int length) throws IOException {
        if (changed == null) {
            changed = rule.apply(readAll());
        }
        String text = changed.text();
        if (next == text.length()) {
            return -1;
        }
        int count = Math.min(length, text.length() - next);
        text.getChars(next, next + count, target, offset);
        next += count;
        return count;
    }

    @Override
    protected int correct(int position) {
        return changed == null ? position : changed.originalStart(position);
    }

    private String readAll() throws IOException {
        StringBuilder original = new StringBuilder();
        char[] buffer = new char[4096];
        int count = input.read(buffer, 0, buffer.length);
        while (count >= 0) {
            original.append(buffer, 0, count);
            count = input.read(buffer, 0, buffer.length);
        }
        return original.toString();
    }
}
