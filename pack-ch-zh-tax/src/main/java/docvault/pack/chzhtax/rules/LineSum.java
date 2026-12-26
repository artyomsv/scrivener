package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The sum of other lines. An empty line is not in it, and an unknown one leaves no sum. */
record LineSum(String lineId, List<String> lines) implements Formula {

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.copyOf(lines);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        if (!areUsable(lines, otherLines)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        List<Operand> operands = operands(lines, otherLines);
        if (operands.isEmpty()) {
            return new Result(List.of(), Optional.empty());
        }
        Steps steps = new Steps();
        steps.round(steps.sum(operands));
        return new Result(steps.all(), Optional.empty());
    }

    static boolean areUsable(Collection<String> lines, Map<String, Money> amounts) {
        return lines.stream()
                .filter(amounts::containsKey)
                .allMatch(line -> Steps.isUsable(Optional.of(amounts.get(line))));
    }

    static List<Operand> operands(Collection<String> lines, Map<String, Money> amounts) {
        return lines.stream()
                .sorted()
                .filter(amounts::containsKey)
                .map(line -> Steps.reference(line, amounts.get(line)))
                .toList();
    }
}
