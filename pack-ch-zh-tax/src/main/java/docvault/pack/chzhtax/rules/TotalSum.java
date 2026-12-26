package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The sum of the lines that go to this one. Some of them can be below 0.
 *
 * @param note what the user does with the sum, if it is clear
 */
record TotalSum(String lineId, Optional<String> note) implements Formula {

    private static final String LINE = "ch-zh-tax.line.";

    /** The endings of a line with one column and of one with two (docs/spec/07, 10.1). */
    private static final List<String> ENDINGS = List.of("", ".state", ".federal");

    static TotalSum of(String shortLine) {
        return new TotalSum(LINE + shortLine, Optional.empty());
    }

    /** ZHprivateTax calculates a total itself, so ours is only for comparison (10.4). */
    static TotalSum total(String shortLine) {
        return new TotalSum(LINE + shortLine, Optional.of(TotalTexts.COMPARE));
    }

    /** The guide gives only lines of the same column, so another ending does no harm here. */
    @Override
    public Set<String> parts(YearFacts facts) {
        String place = lineId.substring(LINE.length()).replaceFirst("\\.(state|federal)$", "");
        return LineInputs.of(Inputs2026.ALL, place).lines().stream()
                .flatMap(line -> ENDINGS.stream().map(ending -> LINE + line + ending))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        if (otherLines.isEmpty()) {
            return AmountSteps.nothing();
        }
        if (!otherLines.values().stream().allMatch(AmountSteps::isFrancs)) {
            return AmountSteps.unclear(AssetTexts.NOT_FRANCS);
        }
        List<Step> steps = new ArrayList<>();
        List<Operand> operands = new ArrayList<>();
        otherLines.forEach((id, amount) -> operands.add(rounded(id, amount, steps)));
        steps.add(AmountSteps.add(operands));
        return new Result(steps, Optional.empty(), note);
    }

    /** An own amount for a line can have Rappen. Then its rounding is a step of the total. */
    static Operand rounded(String lineId, Money amount, List<Step> steps) {
        Operand exact = AmountSteps.reference(lineId, amount);
        Step step = AmountSteps.toFrancs(exact);
        if (amount.amount().stripTrailingZeros().scale() > 0) {
            steps.add(step);
        }
        return AmountSteps.reference(lineId, step.result());
    }
}
