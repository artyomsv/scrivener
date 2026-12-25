package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** A line of form 300 that takes the result of another form. */
record LineTransfer(String lineId, String from) implements Formula {

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.of(from);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Money amount = otherLines.get(from);
        if (amount == null) {
            return new Result(List.of(), Optional.empty());
        }
        Steps steps = new Steps();
        steps.add("test_without_text", List.of(Steps.reference(from, amount)), amount.amount());
        return new Result(steps.all(), Optional.empty());
    }
}
