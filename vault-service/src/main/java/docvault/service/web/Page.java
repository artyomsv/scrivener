package docvault.service.web;

import java.util.List;

/** One part of a long list (docs/spec/03, section 4). */
// holds content
public record Page<T>(List<T> items, long total, int offset, int limit) {

    public Page {
        items = List.copyOf(items);
    }

    /** The part that the request asked for, and the number of all items. */
    public static <T> Page<T> of(PageParams params, List<T> items, long total) {
        return new Page<>(items, total, params.offset(), params.limit());
    }

    @Override
    public String toString() {
        return "Page[" + items.size() + " of " + total + ", offset " + offset + "]";
    }
}
