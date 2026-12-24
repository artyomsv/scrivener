package docvault.text;

import java.util.Arrays;
import java.util.Objects;

/** A changed text that knows for each of its characters the place in the text before the change. */
public final class MappedText {

    private final String text;
    private final int originalLength;
    private final int[] starts;
    private final int[] ends;

    private MappedText(Builder builder, int originalLength) {
        this.text = builder.text.toString();
        this.originalLength = originalLength;
        this.starts = Arrays.copyOf(builder.starts, text.length());
        this.ends = Arrays.copyOf(builder.ends, text.length());
    }

    public String text() {
        return text;
    }

    /**
     * The place of the characters from {@code start} to before {@code end} in the original text.
     * One original character can give two new ones. Half of them still leads to the whole
     * character.
     */
    public TextSpan original(int start, int end) {
        Objects.checkFromToIndex(start, end, text.length());
        int originalStart = originalStart(start);
        return new TextSpan(
                originalStart, start == end ? 0 : Math.max(0, ends[end - 1] - originalStart));
    }

    /** The original place of the character at this position. The end leads to the end. */
    int originalStart(int position) {
        Objects.checkIndex(position, text.length() + 1);
        return position == text.length() ? originalLength : starts[position];
    }

    /**
     * The other way of {@link #originalStart}. Only for a change that takes characters away and
     * makes no new ones.
     */
    int position(int originalStart) {
        if (originalStart == originalLength) {
            return text.length();
        }
        int position = Arrays.binarySearch(starts, originalStart);
        if (position < 0) {
            throw new IllegalArgumentException("no character comes from this place");
        }
        return position;
    }

    /** The second change of a text. The result leads from its end back to the first original. */
    MappedText then(MappedText next) {
        if (next.originalLength != text.length()) {
            throw new IllegalArgumentException("not a change of this text");
        }
        Builder both = new Builder(next.text.length());
        for (int i = 0; i < next.text.length(); i++) {
            TextSpan place = original(next.starts[i], next.ends[i]);
            both.append(next.text.charAt(i), place.start(), place.end());
        }
        return both.build(originalLength);
    }

    /** Never the text: it is content of a paper. */
    @Override
    public String toString() {
        return "MappedText[" + text.length() + " from " + originalLength + " characters]";
    }

    static final class Builder {

        private final StringBuilder text;
        private int[] starts;
        private int[] ends;

        Builder(int expectedLength) {
            this.text = new StringBuilder(expectedLength);
            this.starts = new int[expectedLength];
            this.ends = new int[expectedLength];
        }

        /** Adds characters that all come from the original characters start to before end. */
        void append(String piece, int start, int end) {
            for (int i = 0; i < piece.length(); i++) {
                append(piece.charAt(i), start, end);
            }
        }

        void append(char piece, int start, int end) {
            int position = text.length();
            if (position == starts.length) {
                int larger = 2 * position + 16;
                starts = Arrays.copyOf(starts, larger);
                ends = Arrays.copyOf(ends, larger);
            }
            starts[position] = start;
            ends[position] = end;
            text.append(piece);
        }

        MappedText build(int originalLength) {
            return new MappedText(this, originalLength);
        }
    }
}
