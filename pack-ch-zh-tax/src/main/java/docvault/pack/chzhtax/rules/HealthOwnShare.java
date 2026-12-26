package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Line 319 of form 370: the share of the net income that each person bears (rule C27). */
record HealthOwnShare(String column, RuleConstant rate) implements Formula {

    @Override
    public String lineId() {
        return "ch-zh-tax.line.health.319" + column;
    }

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.of(NetIncome.lineId(column), "ch-zh-tax.line.health.313" + column);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Optional<Money> net =
                Optional.ofNullable(otherLines.get(NetIncome.lineId(column)))
                        .or(() ->
                                Fault.is("no_net")
                                        ? Optional.of(new Money(BigDecimal.ZERO, "CHF"))
                                        : Optional.empty());
        if (net.isEmpty()) {
            return AmountSteps.unclear(HealthTexts.NO_NET_INCOME);
        }
        if (!AmountSteps.isFrancs(net.get())) {
            return AmountSteps.unclear(AssetTexts.NOT_FRANCS);
        }
        BigDecimal share = NetIncome.share(net.get(), rate);
        Steps steps = new Steps();
        steps.round(
                steps.add("health_own_share", NetIncome.operands(net.get(), column, rate), share));
        return new Result(steps.all(), Optional.empty());
    }
}
