package docvault.pack.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** One sum of the overview. Without a checked value there is no total. */
// holds content
public record OverviewSection(
        String id, String nameKey, Optional<Money> total, List<UUID> valueIds) {

    public OverviewSection {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        Objects.requireNonNull(total, "total");
        valueIds = List.copyOf(valueIds);
    }

    @Override
    public String toString() {
        return "OverviewSection[values " + valueIds.size() + "]";
    }
}
