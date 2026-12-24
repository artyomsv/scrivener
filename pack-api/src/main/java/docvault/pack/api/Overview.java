package docvault.pack.api;

import java.util.List;

/** The sums of a year. Values that nobody checked are only counted. */
// holds content
public record Overview(List<OverviewSection> sections, int uncheckedValues) {

    public Overview {
        sections = List.copyOf(sections);
        Rules.check(uncheckedValues >= 0, "uncheckedValues is below 0");
    }

    @Override
    public String toString() {
        return "Overview[sections " + sections.size() + "]";
    }
}
