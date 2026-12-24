package docvault.pack.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** One line of the form, with the way to its amount. */
// holds content
public record GuideField(
        String id,
        String nameKey,
        String originalName,
        GuideFieldState state,
        Optional<Money> amount,
        Optional<String> text,
        List<Step> steps,
        List<UUID> valueIds,
        List<String> sourceNeedIds,
        Optional<String> noteKey) {

    public GuideField {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
        Rules.text(originalName, "originalName");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(amount, "amount");
        Rules.optionalText(text, "text");
        steps = List.copyOf(steps);
        valueIds = List.copyOf(valueIds);
        sourceNeedIds = Rules.texts(sourceNeedIds, "sourceNeedIds");
        Rules.optionalText(noteKey, "noteKey");
    }

    @Override
    public String toString() {
        return "GuideField[steps " + steps.size() + ", values " + valueIds.size() + "]";
    }
}
