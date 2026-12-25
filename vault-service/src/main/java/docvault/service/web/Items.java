package docvault.service.web;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A whole list that is always short, so it has no pages (docs/spec/03, section 9).
 *
 * @param items marked here and not at the record, else the OpenAPI file also has the record without
 *     its type
 */
// holds content
public record Items<T>(@Schema(required = true) List<T> items) {

    public Items {
        items = List.copyOf(items);
    }

    @Override
    public String toString() {
        return "Items[" + items.size() + "]";
    }
}
