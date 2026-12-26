package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** A share of line 310, the net income of one column. The two columns can differ. */
final class NetIncome {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private NetIncome() {}

    static String lineId(String column) {
        return "ch-zh-tax.line.income_total.310" + (Fault.is("column") ? ".state" : column);
    }

    static List<Operand> operands(Money net, String column, RuleConstant rate) {
        return List.of(Steps.reference(lineId(column), net), Steps.constant(rate));
    }

    /** Of a net income below 0 the share is 0. */
    static BigDecimal share(Money net, RuleConstant rate) {
        return net.amount()
                .max(Fault.is("below") ? net.amount() : BigDecimal.ZERO)
                .multiply(rate.value())
                .divide(HUNDRED, 10, RoundingMode.HALF_UP);
    }
}
