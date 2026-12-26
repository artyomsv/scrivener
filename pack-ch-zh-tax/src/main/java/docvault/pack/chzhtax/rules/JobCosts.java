package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The rules C07 to C12 of docs/spec/07, section 11: travel, meals, shift work and the other costs,
 * for each person and column. The next year can use them with its own constants.
 */
final class JobCosts {

    /** A rule for the lines of one person. */
    private interface Rule {
        Formula.Result result(JobFacts job, Map<String, Money> otherLines);
    }

    private record Line(String lineId, Who who, Rule rule) implements Formula {

        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            return rule.result(JobFacts.of(who, facts, entries), otherLines);
        }
    }

    private JobCosts() {}

    static List<Formula> formulas(int year, List<RuleConstant> constants) {
        return Stream.of(Who.ONE, Who.TWO)
                .flatMap(who ->
                        Stream.of(Column.STATE, Column.FEDERAL)
                                .flatMap(column ->
                                        all(who, column, new YearConstants(year, constants))))
                .toList();
    }

    private static Stream<Formula> all(Who who, Column column, YearConstants constants) {
        return Stream.concat(
                lines(who, column, constants),
                new OtherJobCosts(who, column, constants).formulas());
    }

    private static Stream<Formula> lines(Who who, Column column, YearConstants constants) {
        TravelCosts travel = new TravelCosts(constants, column);
        MealCosts meals = new MealCosts(constants);
        return Stream.of(
                line(who, column, 1, (job, others) -> travel.ticket(job)),
                line(who, column, 2, (job, others) -> travel.bicycle(job)),
                line(who, column, 4, (job, others) -> travel.motorVehicle(job)),
                line(who, column, 5, travel::total),
                line(who, column, 6, (job, others) -> meals.reduced(job)),
                line(who, column, 8, (job, others) -> meals.full(job)),
                line(who, column, 10, (job, others) -> meals.shift(job)));
    }

    private static Formula line(Who who, Column column, int line, Rule rule) {
        return new Line(lineId(who, column, line), who, rule);
    }

    static String lineId(Who who, Column column, int line) {
        String ending = column == Column.STATE ? ".state" : ".federal";
        return "ch-zh-tax.line.job_costs." + (who.code(200, 20) + line) + ending;
    }

    /** The constants of one year by their short ID. */
    record YearConstants(int year, List<RuleConstant> all) {

        RuleConstant of(String shortId) {
            String id = "ch-zh-tax." + year + "." + shortId;
            return all.stream()
                    .filter(constant -> constant.id().equals(id))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("no constant " + id));
        }

        RuleConstant of(String shortId, Column column) {
            return of(shortId + (column == Column.STATE ? ".state" : ".federal"));
        }

        BigDecimal value(String shortId) {
            return of(shortId).value();
        }
    }
}
