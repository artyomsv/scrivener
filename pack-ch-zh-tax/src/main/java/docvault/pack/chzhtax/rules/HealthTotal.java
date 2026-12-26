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

/** Line 317 of form 370: the lines above it, and the costs that no insurance covers. */
record HealthTotal(String lineId) implements Formula {

    private static final String PLACE = "health.317";

    @Override
    public Set<String> parts(YearFacts facts) {
        return TotalSum.of(PLACE).parts(facts);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Result notCovered = HealthSum.of(PLACE).result(facts, entries, otherLines);
        if (notCovered.steps().isEmpty()
                && (notCovered.doubt().isPresent() || otherLines.isEmpty())) {
            return notCovered;
        }
        if (!otherLines.values().stream().allMatch(AmountSteps::isFrancs)) {
            return AmountSteps.unclear(AssetTexts.NOT_FRANCS);
        }
        List<Step> steps = new ArrayList<>(notCovered.steps());
        List<Operand> operands = new ArrayList<>();
        otherLines.forEach((id, amount) -> operands.add(TotalSum.rounded(id, amount, steps)));
        if (!notCovered.steps().isEmpty() && !Fault.is("not_covered")) {
            operands.add(AmountSteps.result(notCovered.steps().getLast()));
        }
        steps.add(AmountSteps.add(operands));
        return new Result(steps, notCovered.doubt(), Optional.of(HealthTexts.NOT_ALLOWED));
    }
}
