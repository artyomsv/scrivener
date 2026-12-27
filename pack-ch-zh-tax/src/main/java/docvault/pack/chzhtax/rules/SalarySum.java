package docvault.pack.chzhtax.rules;

import docvault.pack.api.CalculatedValue;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.Operand;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The sum check of the salary certificate (docs/spec/07, section 6.1). */
public final class SalarySum {

    static final String STEP = "net_salary";

    private static final Paper PRINTED = new Paper("salary_certificate", "net_salary", List.of());

    private static final String GROSS = "gross_salary";

    private static final List<String> LESS =
            List.of("social_contributions", "pension_fund_ordinary", "pension_fund_purchase");

    private SalarySum() {}

    /** The net salary of each certificate that has all numbers for it, in the order of the IDs. */
    public static List<CalculatedValue> of(YearFacts facts) {
        return facts.documents().stream()
                .filter(PRINTED::isOf)
                .sorted(Comparator.comparing(DocumentFact::documentId))
                .flatMap(paper -> netSalary(paper).stream())
                .toList();
    }

    private static Optional<CalculatedValue> netSalary(DocumentFact paper) {
        List<Operand> operands = new ArrayList<>();
        for (String field : Stream.concat(Stream.of(GROSS), LESS.stream()).toList()) {
            Optional<ValueFact> value = only(paper, field);
            // A missing number is not 0. Without it, nobody can say that the paper is wrong.
            if (value.isEmpty()) {
                return Optional.empty();
            }
            operands.add(Operands.value(value.get()));
        }
        BigDecimal contributions =
                operands.stream()
                        .skip(1)
                        .map(SalarySum::francs)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        Steps steps = new Steps();
        steps.add(STEP, operands, francs(operands.getFirst()).subtract(contributions));
        return Optional.of(
                new CalculatedValue(
                        paper.documentId(),
                        "ch-zh-tax." + PRINTED.field(),
                        steps.all().getLast().result(),
                        steps.all()));
    }

    /** Two values of one field contradict, so none of them is the number of the paper. */
    private static Optional<ValueFact> only(DocumentFact paper, String field) {
        List<ValueFact> values = Paper.values(paper, field);
        return values.size() == 1 && Steps.isUsable(values.getFirst().money())
                ? Optional.of(values.getFirst())
                : Optional.empty();
    }

    private static BigDecimal francs(Operand operand) {
        return operand.money().orElseThrow().amount();
    }
}
