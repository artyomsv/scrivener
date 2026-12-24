package docvault.text;

/** A piece of a text, counted in UTF-16 units like {@code start} and {@code length} of a page. */
public record TextSpan(int start, int length) {

    public TextSpan {
        if (start < 0 || length < 0) {
            throw new IllegalArgumentException("negative span");
        }
    }

    public int end() {
        return start + length;
    }
}
