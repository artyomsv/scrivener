package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Rule C12: all costs of the jobs of one person in one column, form 360, line 220. */
record JobTotal(LineSum sum, List<Choice> choices) implements Formula {

    /** The form takes the flat amount or the real costs, not both. */
    record Choice(String flatLine, String actualLine, JobFlat flat) {

        private boolean isDouble(Map<String, Money> amounts) {
            return !Fault.is("flat_and_actual")
                    && amounts.containsKey(flatLine)
                    && amounts.containsKey(actualLine);
        }
    }

    @Override
    public String lineId() {
        return sum.lineId();
    }

    @Override
    public Set<String> parts(YearFacts facts) {
        return sum.parts(facts);
    }

    /** With the real costs, the sum does not wait for the flat amount. */
    @Override
    public Set<String> parts(YearFacts facts, List<OwnEntry> entries) {
        Set<String> replaced =
                choices.stream()
                        .filter(choice -> choice.flat().isReplaced(entries))
                        .map(Choice::flatLine)
                        .collect(Collectors.toSet());
        return parts(facts).stream()
                .filter(line -> Fault.is("waits_for_replaced") || !replaced.contains(line))
                .filter(line -> !Fault.is("never_waits") || !isFlat(line))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Result result = sum.result(facts, entries, known(otherLines));
        boolean twice = choices.stream().anyMatch(choice -> choice.isDouble(otherLines));
        return twice && result.doubt().isEmpty()
                ? new Result(result.steps(), Optional.of(OtherCostTexts.FLAT_AND_ACTUAL))
                : result;
    }

    private boolean isFlat(String line) {
        return choices.stream().anyMatch(choice -> choice.flatLine().equals(line));
    }

    private static Map<String, Money> known(Map<String, Money> amounts) {
        return amounts.entrySet().stream()
                .filter(line -> !Fault.is("weekly_stay") || !line.getKey().contains(".286"))
                .filter(line -> !Fault.is("side_job") || !line.getKey().contains(".216."))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
