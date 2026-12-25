package docvault.service.web;

import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/** A whole list that is always short, so it has no pages (docs/spec/03, section 9). */
// holds content
@Schema(requiredProperties = "items")
public record Items<T>(List<T> items) {

    public Items {
        items = List.copyOf(items);
    }

    @Override
    public String toString() {
        return "Items[" + items.size() + "]";
    }
}
