package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OverviewSection;
import java.math.BigDecimal;

/**
 * One section of a year, as another year sees it (docs/spec/07, section 9.3).
 *
 * @param isOpen true if a paper that is in no sum can have an amount for the section, also one that
 *     nobody read
 */
// holds content
record OverviewSum(OverviewSection section, boolean isOpen) {

    boolean hasTotal() {
        return section.total().isPresent();
    }

    /** Each paper of the section is in the sum, so another year can be compared with it. */
    boolean isSure() {
        return hasTotal() && !isOpen;
    }

    /** No paper of the year is about the section. */
    boolean isEmpty() {
        return !hasTotal() && !isOpen;
    }

    /** 0 also without a sum, so ask {@link #hasTotal()} first. */
    BigDecimal francs() {
        return section.total().map(Money::amount).orElse(BigDecimal.ZERO);
    }

    @Override
    public String toString() {
        return "OverviewSum[]";
    }
}
