package docvault.text;

import java.util.Objects;

/** A piece of one page of a source. The pages count from 1. */
public record Passage(int page, TextSpan place) {

    public Passage {
        Objects.requireNonNull(place, "place");
        if (page < 1) {
            throw new IllegalArgumentException("pages count from 1");
        }
    }
}
