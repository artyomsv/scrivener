package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The values of the papers that go to one line, with those that decided about it.
 *
 * @param open a paper does not say whose it is or which line it is for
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
                for (ValueFact value : paper.values(document)) {
                    List<Match> matches = new ArrayList<>();
                    matches.add(household.owns(inputs.who(), document, value));
                    paper.choices().forEach(choice -> matches.add(choice.match(document)));
                    if (!matches.contains(Match.NO)) {
                        values.add(value);
                        paper.choices().forEach(choice -> values.addAll(choice.values(document)));
                        open |= matches.contains(Match.OPEN);
                    }
                }
            }
        }
        return new PaperValues(List.copyOf(values), open);
    }
}
