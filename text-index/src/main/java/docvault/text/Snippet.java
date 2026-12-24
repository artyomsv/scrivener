package docvault.text;

import java.util.List;

/** A short plain text of a page and the places of the hits in it (part 05, section 16.2). */
// holds content
public record Snippet(String text, List<TextSpan> places) {

    /** Counted in UTF-16 units, as the places. */
    public static final int MAX_LENGTH = 200;

    public Snippet {
        places = List.copyOf(places);
    }

    /** Never the text: it is content of a paper. */
    @Override
    public String toString() {
        return "Snippet[" + text.length() + " characters, " + places.size() + " places]";
    }
}
