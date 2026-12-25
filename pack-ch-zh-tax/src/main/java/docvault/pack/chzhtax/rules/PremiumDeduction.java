package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Rule C18, line 270: the lower amount of the premiums and the limit. */
record PremiumDeduction(String lineId, String paid, String limit) implements Formula {

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.of(paid, limit);
    }

    /** One amount alone is no deduction. */
    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        if (!otherLines.keySet().containsAll(parts(facts))) {
            return new Result(List.of(), Optional.empty());
        }
        if (!LineSum.areUsable(parts(facts), otherLines)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        Steps steps = new Steps();
        steps.round(
                steps.min(
                        List.of(
                                Steps.reference(paid, otherLines.get(paid)),
                                Steps.reference(
                                        limit,
                                        new Money(
                                                otherLines.get(limit).amount().add(BigDecimal.ONE),
                                                "CHF")))));
        return new Result(steps.all(), Optional.empty());
    }
}
