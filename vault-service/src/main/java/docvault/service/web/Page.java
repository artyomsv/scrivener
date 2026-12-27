package docvault.service.web;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** One part of a long list (docs/spec/03, section 4). Each field is marked as in {@link Items}. */
// holds content
public record Page<T>(
        @Schema(required = true) List<T> items,
        @Schema(required = true) long total,
        @Schema(required = true) int offset,
        @Schema(required = true) int limit) {

    public Page {
        items = List.copyOf(items);
    }

    /** The part that the request asked for, and the number of all items. */
    public static <T> Page<T> of(PageParams params, List<T> items, long total) {
        return new Page<>(items, total, params.offset(), params.limit());
    }

    @Override
    public String toString() {
        return "Page[" + items.size() + "]";
    }
}
