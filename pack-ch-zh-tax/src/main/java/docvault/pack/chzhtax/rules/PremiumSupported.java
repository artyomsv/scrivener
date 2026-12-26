package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rule C17, the lines 614 and 615. The pack has no rule for the deduction for supported persons, so
 * the own amount of the user says if there is one.
 *
 * @param deduction the line with the deduction for supported persons
 * @param extra the amount for one person
 */
record PremiumSupported(String lineId, String deduction, RuleConstant extra) implements Formula {

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Money typed = otherLines.get(deduction);
        if (typed != null && typed.amount().signum() == 0) {
            return new Result(List.of(), Optional.empty());
        }
        long persons =
                facts.persons().stream().filter(person -> person.role().equals("OTHER")).count();
        if (persons != 1 || !Steps.isUsable(Optional.ofNullable(typed))) {
            return new Result(List.of(), Optional.of(PremiumTexts.SUPPORTED));
        }
        Steps steps = new Steps();
        steps.add(
                "premium_supported",
                List.of(Steps.reference(deduction, typed), Steps.constant(extra)),
                extra.value());
        return new Result(steps.all(), Optional.empty());
    }
}
