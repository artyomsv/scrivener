package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Rules C10 and C11, the flat amount: form 360, lines 212 and 216.
 *
 * @param reducible the person whose flat amount is lower for a part of a year or part-time work.
 *     Only the federal order says so, and only for the main job
 */
record FlatJobCosts(String lineId, JobFlat flat, Optional<Who> reducible) implements Formula {

    private static final String FEDERAL_ORDER = "ch-zh-tax.src.ch_job_costs";

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.of(flat.income());
    }

    @Override
    public List<String> sources() {
        return reducible.isPresent() ? List.of(FEDERAL_ORDER) : List.of();
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Money salary = otherLines.get(flat.income());
        if (salary == null || flat.isReplaced(entries)) {
            return new Result(List.of(), Optional.empty());
        }
        if (!Steps.isUsable(Optional.of(salary))) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        Steps steps = new Steps();
        BigDecimal exact = flat.write(steps, salary);
        steps.round(exact);
        // No paper says the part of the time, and no order says the part of the amount.
        Optional<String> partTime = reducible.map(who -> OtherCostTexts.PART_TIME);
        boolean partYear =
                reducible
                        .filter(who -> !JobFacts.of(who, facts, entries).isWholeYear())
                        .isPresent();
        Optional<String> doubt =
                flat.low().value().compareTo(salary.amount()) > 0
                        ? Optional.of(OtherCostTexts.ABOVE_SALARY)
                        : partTime.filter(note -> partYear);
        return new Result(steps.all(), doubt, partTime);
    }
}
