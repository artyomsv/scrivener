package docvault.pack.api;

import java.util.List;

/** The help to fill in a form. */
// holds content
public record Guide(String formNameKey, List<GuideSection> sections) {

    public Guide {
        Rules.text(formNameKey, "formNameKey");
        sections = List.copyOf(sections);
    }

    @Override
    public String toString() {
        return "Guide[sections " + sections.size() + "]";
    }
}
