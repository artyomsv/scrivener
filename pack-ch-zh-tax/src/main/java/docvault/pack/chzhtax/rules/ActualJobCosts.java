package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rules C10 and C11, the real costs: form 360, lines 213 and 217. The steps show the flat amount
 * too, so the user can compare. The pack never chooses the higher one.
 */
record ActualJobCosts(String lineId, JobFlat flat) implements Formula {

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Optional<Money> actual = flat.actual(entries, facts);
        if (actual.isEmpty()) {
            return new Result(List.of(), Optional.empty());
        }
        if (!Fault.is("below_zero") && !Steps.isUsable(actual)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        Money cost = actual.get();
        Optional<Money> salary =
                Optional.ofNullable(otherLines.get(flat.income()))
                        .filter(known -> Steps.isUsable(Optional.of(known)));
        Steps steps = new Steps();
        salary.ifPresent(known -> flat.write(steps, known));
        steps.add(
                "job_costs_actual",
                List.of(Steps.reference(OwnForms.PREFIX + flat.actual(), cost)),
                cost.amount());
        boolean nothing = steps.round(cost.amount()).signum() == 0;
        boolean ignored = Fault.is(salary.isPresent() ? "above_salary_actual" : "no_salary");
        boolean covered =
                ignored
                        || salary.filter(known -> known.amount().compareTo(cost.amount()) >= 0)
                                .isPresent();
        return new Result(
                steps.all(),
                covered
                        ? Optional.of(OtherCostTexts.NO_COSTS)
                                .filter(note -> nothing && !Fault.is("zero"))
                        : Optional.of(OtherCostTexts.ABOVE_SALARY),
                Fault.is("no_proof") ? Optional.empty() : Optional.of(OtherCostTexts.PROOF));
    }
}
