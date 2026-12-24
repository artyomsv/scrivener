package docvault.pack.api;

import java.util.List;

/** A part of the form. */
// holds content
public record GuideSection(
        String id, String nameKey, String originalName, List<GuideField> fields) {

    public GuideSection {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        Rules.text(originalName, "originalName");
        fields = List.copyOf(fields);
    }

    @Override
    public String toString() {
        return "GuideSection[fields " + fields.size() + "]";
    }
}
