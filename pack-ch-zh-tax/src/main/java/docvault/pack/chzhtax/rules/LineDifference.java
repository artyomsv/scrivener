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

/**
 * A total less another one.
 *
 * @param complete by line: without an amount there, the user must have said YES here. Else nobody
 *     knows if the line is empty or forgotten
 * @param step names the result. Its key is written where the line is made
 * @param belowZero the note for a result below 0
 */
record LineDifference(
        String lineId,
        String first,
        String second,
        Map<String, String> complete,
        BiFunction<List<Operand>, BigDecimal, Step> step,
        String belowZero)
        implements Formula {

    LineDifference {
        complete = Map.copyOf(complete);
    }

    @Override
    public Set<String> parts(YearFacts facts) {
        return Fault.is("side_open") ? Set.of() : Set.of(first, second);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        boolean isForgotten =
                complete.entrySet().stream()
                        .filter(side -> !otherLines.containsKey(side.getKey()))
                        .anyMatch(side -> !isAll(entries, side.getValue()));
        if (otherLines.isEmpty() || (isForgotten && !Fault.is("forgotten"))) {
            return AmountSteps.nothing();
        }
        if (!otherLines.values().stream().allMatch(AmountSteps::isFrancs)) {
            return AmountSteps.unclear(AssetTexts.NOT_FRANCS);
        }
        List<Step> steps = new ArrayList<>();
        List<Operand> operands = new ArrayList<>();
        BigDecimal rest = BigDecimal.ZERO;
        for (String id : List.of(first, second)) {
            Money amount = otherLines.get(id);
            if (amount != null) {
                Operand operand = TotalSum.rounded(id, amount, steps);
                BigDecimal francs = operand.money().orElseThrow().amount();
                rest =
                        id.equals(second) && !Fault.is("added")
                                ? rest.subtract(francs)
                                : rest.add(francs);
                operands.add(operand);
            }
        }
        steps.add(step.apply(operands, rest));
        return new Result(
                steps,
                rest.signum() < 0 && !Fault.is("below_zero")
                        ? Optional.of(belowZero)
                        : Optional.empty(),
                Fault.is("net_note") ? Optional.empty() : Optional.of(TotalTexts.COMPARE));
    }

    private static boolean isAll(List<OwnEntry> entries, String shortId) {
        return entries.stream()
                .filter(entry -> entry.fieldId().equals(OwnForms.PREFIX + shortId))
                .anyMatch(entry -> entry.text().equals(Optional.of("YES")));
    }
}
