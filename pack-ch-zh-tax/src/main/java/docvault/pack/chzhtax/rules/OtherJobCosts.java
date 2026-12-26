package docvault.pack.chzhtax.rules;

import docvault.pack.chzhtax.rules.JobCosts.YearConstants;
import docvault.pack.chzhtax.rules.JobTotal.Choice;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The rules C10 to C12 of docs/spec/07, section 11, for one person and one column. */
record OtherJobCosts(Who who, Column column, YearConstants constants) {

    Stream<Formula> formulas() {
        JobFlat main = flat(100, "job_costs_actual", "job_costs");
        JobFlat side = flat(102, "side_job_costs_actual", "side_job");
        List<String> order =
                column == Column.FEDERAL ? List.of(FlatJobCosts.FEDERAL_ORDER) : List.of();
        List<Choice> choices =
                List.of(new Choice(line(12), line(13), main), new Choice(line(16), line(17), side));
        String weeklyStay = "ch-zh-tax.line.job_costs." + who.code(2860, 1) + ending();
        List<String> parts =
                Stream.concat(
                                Stream.of(5, 6, 8, 10, 12, 13, 16, 17).map(this::line),
                                Stream.of(weeklyStay))
                        .toList();
        return Stream.of(
                new FlatJobCosts(line(12), main, Optional.of(who), order),
                new ActualJobCosts(line(13), main),
                new FlatJobCosts(line(16), side, Optional.empty(), List.of()),
                new ActualJobCosts(line(17), side),
                new JobTotal(new LineSum(line(20), parts), choices),
                new LineTransfer(PensionFormulas.LINE + who.code(220, 20) + ending(), line(20)));
    }

    private JobFlat flat(int income, String actual, String constant) {
        return new JobFlat(
                "ch-zh-tax.line.income." + who.code(income, 1),
                who.own(actual),
                constants.of(constant + "_rate"),
                constants.of(constant + "_min"),
                constants.of(constant + "_max"));
    }

    private String line(int line) {
        return JobCosts.lineId(who, column, line);
    }

    private String ending() {
        return column == Column.STATE ? ".state" : ".federal";
    }
}
