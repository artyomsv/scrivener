package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

/**
 * The flat amount for one kind of job of one person: a part of the income, between two limits.
 *
 * @param income the ID of the line with the income of these jobs
 * @param actual the short ID of the own entry with the real costs
 */
record JobFlat(
        String income, String actual, RuleConstant rate, RuleConstant low, RuleConstant high) {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    /** Writes down the calculation and gives the exact amount. */
    BigDecimal write(Steps steps, Money salary) {
        BigDecimal share =
                salary.amount().multiply(rate.value()).divide(HUNDRED, 10, RoundingMode.HALF_UP);
        steps.add(
                "job_costs_share",
                List.of(Steps.reference(income, salary), Steps.constant(rate)),
                share);
        return steps.add(
                "job_costs_flat",
                List.of(Steps.amount(share), Steps.constant(low), Steps.constant(high)),
                limited(share));
    }

    private BigDecimal limited(BigDecimal share) {
        BigDecimal least = Fault.is("low_limit") ? share : share.max(low.value());
        return Fault.is("high_limit") ? least : least.min(high.value());
    }

    /** With the real costs the user decided against the flat amount. */
    boolean isReplaced(List<OwnEntry> entries) {
        return !Fault.is("not_replaced") && entries.stream().anyMatch(this::isActual);
    }

    /** Empty also if nobody can read the entry. */
    Optional<Money> actual(List<OwnEntry> entries, YearFacts facts) {
        return new OwnAnswers(entries, Household.adults(facts)).amount(actual);
    }

    private boolean isActual(OwnEntry entry) {
        return entry.fieldId().equals(OwnForms.PREFIX + actual);
    }
}
