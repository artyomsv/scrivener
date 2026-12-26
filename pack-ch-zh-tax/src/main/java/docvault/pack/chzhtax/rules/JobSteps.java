package docvault.pack.chzhtax.rules;

import docvault.pack.api.Operand;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** The steps of one line of the job costs: an amount, perhaps a limit, and the rounding. */
final class JobSteps {

    private final Steps all = new Steps();

    JobSteps add(String operation, BigDecimal result, List<Operand> operands) {
        all.add(operation, operands, result);
        return this;
    }

    /** The smaller one of the amount until here and a limit. */
    JobSteps limit(RuleConstant limit) {
        BigDecimal amount = last();
        return add(
                "year_limit",
                amount.min(limit.value()),
                List.of(Operands.amount(amount), Operands.constant(limit)));
    }

    /** docs/spec/07, 10.5: the form has no Rappen. */
    Result round(Optional<String> doubt, Optional<String> note) {
        all.round(last());
        return new Result(all.all(), doubt, note);
    }

    Result round(Optional<String> doubt) {
        return round(doubt, Optional.empty());
    }

    private BigDecimal last() {
        return all.all().getLast().result().amount();
    }
}
