package docvault.pack.chzhtax.rules;

import docvault.pack.api.Operand;
import docvault.pack.chzhtax.rules.Formula.Result;
import docvault.pack.chzhtax.rules.JobCosts.YearConstants;
import docvault.pack.chzhtax.rules.JobFacts.Box;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Rules C08 and C09: meals outside and shift work, form 360, line 2. A day counts for one of the
 * two. The own entries have only the number of the days, so the pack compares their sums.
 */
record MealCosts(YearConstants constants) {

    private static final String MEALS = "meal_days";
    private static final String SHIFTS = "shift_days";
    private static final String WORK_DAYS = "travel_days";
    private static final String CANTEEN = "canteen";

    Result reduced(JobFacts job) {
        return meals(job, true);
    }

    Result full(JobFacts job) {
        return meals(job, false);
    }

    private Result meals(JobFacts job, boolean reduced) {
        Optional<BigDecimal> days = job.number(MEALS);
        if (days.isEmpty()) {
            return JobSteps.nothing(GuideNotes.ANSWER_MISSING);
        }
        if (days.get().signum() == 0) {
            return JobSteps.nothing();
        }
        Box box = job.box(CANTEEN);
        if (box.mixed() || box.crossed() != reduced) {
            return new Result(List.of(), box.doubt());
        }
        return daily(job, MEALS, days.get(), mealRate(box), mealLimit(box), box.doubt());
    }

    Result shift(JobFacts job) {
        Optional<BigDecimal> days = job.number(SHIFTS);
        if (days.isEmpty()) {
            return JobSteps.nothing(GuideNotes.ANSWER_MISSING);
        }
        if (days.get().signum() == 0) {
            return JobSteps.nothing();
        }
        boolean unclear = !job.hasMainJob() || (isCount(job, MEALS) && !job.box(CANTEEN).sure());
        return daily(
                job,
                SHIFTS,
                days.get(),
                constants.of("shift_day"),
                constants.of("shift_year"),
                unclear ? Optional.of(GuideNotes.CERTIFICATE_UNCLEAR) : Optional.empty());
    }

    private Result daily(
            JobFacts job,
            String entry,
            BigDecimal days,
            RuleConstant rate,
            RuleConstant limit,
            Optional<String> doubt) {
        JobSteps steps = new JobSteps();
        Optional<String> twice = compare(job, steps);
        List<Operand> operands =
                List.of(JobSteps.answer(job.who().own(entry), days), JobSteps.constant(rate));
        return steps.add(entry, days.multiply(rate.value()), operands)
                .limit(limit)
                .round(twice.or(() -> doubt));
    }

    /**
     * More days than work days, or more than the amount of one year for both together: then some
     * day counts twice, or the deductions add up, which the order of the canton does not permit.
     */
    private Optional<String> compare(JobFacts job, JobSteps steps) {
        if (job.isUnreadable(MEALS) || job.isUnreadable(SHIFTS) || job.isUnreadable(WORK_DAYS)) {
            return Optional.of(GuideNotes.ANSWER_MISSING);
        }
        BigDecimal meals = job.number(MEALS).orElse(BigDecimal.ZERO);
        BigDecimal shifts = job.number(SHIFTS).orElse(BigDecimal.ZERO);
        Optional<BigDecimal> workDays = job.number(WORK_DAYS);
        boolean both = meals.signum() > 0 && shifts.signum() > 0;
        BigDecimal most = workDays.orElse(constants.value("travel_days_usual"));
        boolean tooMany = (both || workDays.isPresent()) && meals.add(shifts).compareTo(most) > 0;
        boolean tooMuch =
                both
                        && together(job, steps, meals, shifts)
                                        .compareTo(constants.value("shift_year"))
                                > 0;
        return tooMany || tooMuch ? Optional.of(GuideNotes.MEAL_AND_SHIFT) : Optional.empty();
    }

    /** The first step, so the guide shows why it asks. */
    private BigDecimal together(JobFacts job, JobSteps steps, BigDecimal meals, BigDecimal shifts) {
        Box box = job.box(CANTEEN);
        RuleConstant shiftRate = constants.of("shift_day");
        RuleConstant shiftLimit = constants.of("shift_year");
        BigDecimal sum =
                meals.multiply(mealRate(box).value())
                        .min(mealLimit(box).value())
                        .add(shifts.multiply(shiftRate.value()).min(shiftLimit.value()));
        Operand most =
                job.number(WORK_DAYS)
                        .map(days -> JobSteps.answer(job.who().own(WORK_DAYS), days))
                        .orElseGet(() -> JobSteps.constant(constants.of("travel_days_usual")));
        steps.add(
                "meal_and_shift",
                sum,
                List.of(
                        JobSteps.answer(job.who().own(MEALS), meals),
                        JobSteps.constant(mealRate(box)),
                        JobSteps.constant(mealLimit(box)),
                        JobSteps.answer(job.who().own(SHIFTS), shifts),
                        JobSteps.constant(shiftRate),
                        JobSteps.constant(shiftLimit),
                        most));
        return sum;
    }

    private RuleConstant mealRate(Box box) {
        return constants.of(box.crossed() ? "meal_day_reduced" : "meal_day_full");
    }

    private RuleConstant mealLimit(Box box) {
        return constants.of(box.crossed() ? "meal_year_reduced" : "meal_year_full");
    }

    private static boolean isCount(JobFacts job, String name) {
        return job.number(name).filter(days -> days.signum() > 0).isPresent();
    }
}
