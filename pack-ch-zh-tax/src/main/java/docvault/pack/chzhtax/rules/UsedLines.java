package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.GuideSection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Says which lines of a guide are used, by the rule of docs/spec/07, section 14. */
final class UsedLines {

    /** By section and code. A line with two columns has two fields. */
    private final Map<String, List<GuideField>> fields = new HashMap<>();

    /** The lines that go to a line. */
    private final Map<String, List<String>> sources;

    UsedLines(RuleSet rules, List<GuideSection> guide) {
        Map<String, GuideField> byId =
                guide.stream()
                        .flatMap(section -> section.fields().stream())
                        .collect(Collectors.toMap(GuideField::id, Function.identity()));
        rules.sections().stream()
                .flatMap(section -> section.all().stream())
                .filter(line -> byId.containsKey(line.id()))
                .collect(Collectors.groupingBy(FormLine::place))
                .forEach((place, lines) ->
                        fields.put(
                                place, lines.stream().map(line -> byId.get(line.id())).toList()));
        this.sources =
                rules.inputs().stream()
                        .collect(Collectors.toMap(LineInputs::line, LineInputs::lines));
    }

    List<GuideField> fields(String place) {
        return fields.getOrDefault(place, List.of());
    }

    /**
     * @param values the values of the papers that the attachment names
     */
    boolean isUsed(String place, Set<UUID> values) {
        return fields(place).stream().anyMatch(field -> isUsed(field, place, values));
    }

    /**
     * Not the state alone: in a year that is only in part in Zurich, each line is NOT_SUPPORTED,
     * also an empty one. Not the amount alone: it can come from another paper, and that does not
     * ask for the paper of this attachment. The salary certificate can hold the payment to the
     * pension fund already.
     */
    private boolean isUsed(GuideField field, String place, Set<UUID> values) {
        if (field.state() == GuideFieldState.EMPTY) {
            return false;
        }
        if (field.valueIds().stream().anyMatch(values::contains) || hasOwnEntry(field)) {
            return true;
        }
        List<String> others = sources.getOrDefault(place, List.of());
        if (field.valueIds().isEmpty() && others.isEmpty()) {
            return field.amount().isPresent() || field.state() != GuideFieldState.NOT_SUPPORTED;
        }
        return others.stream().anyMatch(other -> isUsed(other, values));
    }

    private static boolean hasOwnEntry(GuideField field) {
        return field.steps().stream()
                .flatMap(step -> step.operands().stream())
                .anyMatch(OwnCostRow::isOwn);
    }
}
