package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Rule C16: all premiums and the savings interest, less the premium reductions. */
record PremiumsPaid(String lineId, String premiums, String reduction) implements Formula {

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.of(premiums, reduction);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Money less = otherLines.getOrDefault(reduction, new Money(BigDecimal.ZERO, "CHF"));
        Money paid = otherLines.getOrDefault(premiums, new Money(BigDecimal.ZERO, "CHF"));
        if (!Steps.isUsable(Optional.of(paid)) || !Steps.isUsable(Optional.of(less))) {
            return Result.unclear(PensionTexts.AMOUNT_UNUSABLE);
        }
        if (less.amount().compareTo(paid.amount()) > 0) {
            return Result.unclear(PremiumTexts.REDUCTION_HIGH);
        }
        if (!otherLines.containsKey(premiums)) {
            return Result.nothing();
        }
        List<Operand> operands =
                otherLines.containsKey(reduction)
                        ? List.of(
                                Operands.reference(premiums, paid),
                                Operands.reference(reduction, less))
                        : List.of(Operands.reference(premiums, paid));
        Steps steps = new Steps();
        steps.round(steps.add("subtract", operands, paid.amount().subtract(less.amount())));
        return new Result(steps.all(), Optional.empty());
    }
}
