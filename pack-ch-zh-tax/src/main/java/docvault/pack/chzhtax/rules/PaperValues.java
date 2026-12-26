package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The values of the papers that go to one line, with those that decided about it.
 *
 * @param open a paper does not say whose it is or which line it is for, or a value is missing that
 *     each paper of its type has
 */
record PaperValues(List<ValueFact> values, boolean open) {

    static PaperValues of(LineInputs inputs, YearFacts facts, Household household) {
        Set<ValueFact> values = new LinkedHashSet<>();
        boolean open = false;
        for (DocumentFact document : facts.documents()) {
            for (Paper paper : inputs.papers()) {
                if (!paper.isOf(document)) {
                    continue;
                }
                List<ValueFact> found = paper.values(document);
                for (ValueFact value : found) {
                    Match owner =
                            paper.isForChildren() && isOfAChild(value, facts)
                                    ? household.owns(inputs.who(), document)
                                    : household.owns(inputs.who(), document, value);
                    Match match = paper.match(document, owner);
                    if (match != Match.NO) {
                        values.add(value);
                        paper.choices().forEach(choice -> values.addAll(choice.values(document)));
                        open |= match == Match.OPEN;
                    }
                }
                if (found.isEmpty()
                        && paper.isNeeded(document)
                        && paper.match(document, household.owns(inputs.who(), document))
                                != Match.NO) {
                    paper.choices().forEach(choice -> values.addAll(choice.values(document)));
                    open = true;
                }
            }
        }
        return new PaperValues(List.copyOf(values), open);
    }

    private static boolean isOfAChild(ValueFact value, YearFacts facts) {
        return facts.persons().stream()
                .filter(person -> person.role().equals("CHILD"))
                .anyMatch(child -> value.personId().equals(Optional.of(child.personId())));
    }

    /** The values of one field, without those that only decided about the line. */
    List<ValueFact> of(String field) {
        return values.stream().filter(value -> Paper.isField(value, field)).toList();
    }
}
