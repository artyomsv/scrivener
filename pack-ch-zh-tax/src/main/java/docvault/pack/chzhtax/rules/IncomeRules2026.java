package docvault.pack.chzhtax.rules;

import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The rules C01 to C03 of docs/spec/07, section 11: salary and allowances. */
final class IncomeRules2026 {

    private static final String NET_SALARY = "net_salary";

    private static final String PERIOD = "period_from";

    static final List<Formula> ALL =
            Stream.of(Who.ONE, Who.TWO).flatMap(IncomeRules2026::lines).toList();

    private IncomeRules2026() {}

    private static Stream<Formula> lines(Who who) {
        return Stream.of(
                PaperSum.of(
                        "income." + who.code(100, 1), NET_SALARY, PERIOD, IncomeRules2026::mainJob),
                PaperSum.of(
                        "income." + who.code(102, 1), NET_SALARY, PERIOD, IncomeRules2026::sideJob),
                PaperSum.of("income." + who.code(140, 1), "amount", "kind"),
                PaperSum.of("income." + who.code(142, 1), "amount", "kind"));
    }

    private static Optional<String> mainJob(YearFacts facts, PaperValues papers) {
        if (isTwiceOnAPaper(facts, papers)) {
            return Optional.of(IncomeTexts.TWICE_ON_PAPER);
        }
        if (isOfAnotherYear(facts, papers)) {
            return Optional.of(HealthTexts.OTHER_YEAR);
        }
        return papers.of(NET_SALARY).size() > 1
                ? Optional.of(IncomeTexts.ADD_LIST)
                : Optional.empty();
    }

    /** Income with the source tax of the law against undeclared work is not for the return. */
    private static Optional<String> sideJob(YearFacts facts, PaperValues papers) {
        if (isTwiceOnAPaper(facts, papers)) {
            return Optional.of(IncomeTexts.TWICE_ON_PAPER);
        }
        if (isOfAnotherYear(facts, papers)) {
            return Optional.of(HealthTexts.OTHER_YEAR);
        }
        return papers.of("source_tax").stream().allMatch(IncomeRules2026::isZero)
                ? Optional.empty()
                : Optional.of(IncomeTexts.SOURCE_TAX);
    }

    private static boolean isZero(ValueFact value) {
        return value.money().filter(money -> money.amount().signum() == 0).isPresent();
    }

    /** A certificate in the wrong year would be a correct amount in the wrong return. */
    private static boolean isOfAnotherYear(YearFacts facts, PaperValues papers) {
        return OtherYear.isAmong(facts, papers.of(NET_SALARY), PERIOD, "period_to");
    }

    /** A certificate has one net salary for one person, so two of them contradict. */
    private static boolean isTwiceOnAPaper(YearFacts facts, PaperValues papers) {
        List<ValueFact> salaries = papers.of(NET_SALARY);
        return facts.documents().stream()
                .anyMatch(document ->
                        salaries.stream().filter(document.values()::contains).count() > 1);
    }
}
