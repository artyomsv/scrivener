package docvault.text;

import java.util.List;

/** Shows places in a text, so that a test can be read. */
final class Marks {

    private Marks() {}

    static String show(String text, List<TextSpan> places) {
        StringBuilder marked = new StringBuilder(text);
        for (TextSpan place : places.reversed()) {
            marked.insert(place.end(), ']').insert(place.start(), '[');
        }
        return marked.toString();
    }
}
