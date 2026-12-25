package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Rule C31 of docs/spec/07, section 11: a fixed amount for a couple, only for the federal tax. */
record CoupleDeductionFormula(String lineId, RuleConstant amount) implements Formula {

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        if (facts.persons().stream().noneMatch(person -> person.role().equals("PARTNER"))) {
            return ChildSteps.nothing();
        }
        return new Result(
                List.of(
                        ChildSteps.step(
                                "couple_deduction",
                                List.of(ChildSteps.constant(amount)),
                                amount.value())),
                Optional.empty());
    }
}
