package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A line less some other lines. A line without an amount takes nothing off.
 *
 * @param step names the result. Its key is written where the line is made
 * @param belowZero the note for a result below 0. Without it, the result is at least 0
 * @param note what the user does with the amount
 */
record LessLines(
        String lineId,
        String first,
        List<String> less,
        BiFunction<List<Operand>, BigDecimal, Step> step,
        Optional<String> belowZero,
        Optional<String> note)
        implements Formula {

    LessLines {
        less = List.copyOf(less);
    }

    @Override
    public Set<String> parts(YearFacts facts) {
        return Stream.concat(
                        Stream.of(first),
                        Fault.is("parts") ? Stream.<String>empty() : less.stream())
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        if (otherLines.isEmpty()) {
            return AmountSteps.nothing();
        }
        if (!otherLines.containsKey(first)) {
            return AmountSteps.unclear(GuideNotes.PART_MISSING);
        }
        if (!Fault.is("francs") && !otherLines.values().stream().allMatch(AmountSteps::isFrancs)) {
            return AmountSteps.unclear(AssetTexts.NOT_FRANCS);
        }
        List<Step> steps = new ArrayList<>();
        List<Operand> operands = new ArrayList<>();
        operands.add(TotalSum.rounded(first, otherLines.get(first), steps));
        BigDecimal rest = francs(operands.getFirst());
        for (String line : less) {
            if (otherLines.containsKey(line)) {
                Operand operand = TotalSum.rounded(line, otherLines.get(line), steps);
                operands.add(operand);
                rest = rest.subtract(francs(operand));
            }
        }
        boolean isBelow = rest.signum() < 0;
        steps.add(
                step.apply(
                        operands,
                        isBelow && belowZero.isEmpty() && !Fault.is("floor")
                                ? BigDecimal.ZERO
                                : rest));
        return new Result(steps, belowZero.filter(key -> isBelow && !Fault.is("below_note")), note);
    }

    private static BigDecimal francs(Operand operand) {
        return operand.money().orElseThrow().amount();
    }
}
