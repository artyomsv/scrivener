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
 * @param mainJob the person, if the line is for the main job. Its flat amount is lower for a part
 *     of a year or part-time work. Only the federal order says so. The order of the canton is
 *     silent, so its column asks too
 * @param sources the official sources of the rule itself
 */
record FlatJobCosts(String lineId, JobFlat flat, Optional<Who> mainJob, List<String> sources)
        implements Formula {

    static final String FEDERAL_ORDER = "ch-zh-tax.src.ch_job_costs";

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.of(flat.income());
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
        Optional<String> partTime = mainJob.map(who -> OtherCostTexts.PART_TIME);
        boolean silent =
                Fault.is("whole_year")
                        || (Fault.is("state_silent") && sources.isEmpty())
                        || (Fault.is("federal_silent") && !sources.isEmpty());
        boolean partYear =
                !silent
                        && mainJob.filter(who -> !JobFacts.of(who, facts, entries).isWholeYear())
                                .isPresent();
        Optional<String> doubt =
                !Fault.is("above_salary_flat") && flat.low().value().compareTo(salary.amount()) > 0
                        ? Optional.of(OtherCostTexts.ABOVE_SALARY)
                        : partTime.filter(note -> partYear);
        return new Result(steps.all(), doubt, Fault.is("no_note") ? Optional.empty() : partTime);
    }
}
