package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.Overview;
import docvault.pack.api.OverviewSection;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The sums of a year (docs/spec/07, section 9.1). Only checked values are in a sum. */
public final class OverviewRules {

    static final String PREFIX = "ch-zh-tax.ov.";

    private final YearFacts facts;
    private final ReturnFacts data;

    private OverviewRules(YearFacts unsorted) {
        this.facts = SortedFacts.of(unsorted);
        this.data = new ReturnFacts(facts, List.of());
    }

    public static Overview of(YearFacts facts) {
        List<Sum> sums = sums(facts);
        return new Overview(
                sums.stream().map(Sum::section).toList(),
                sums.stream().mapToInt(Sum::unchecked).sum());
    }

    /** One for each row of the table, in its order. */
    static List<Sum> sums(YearFacts facts) {
        OverviewRules rules = new OverviewRules(facts);
        return OverviewRow.ALL.stream().map(rules::sum).toList();
    }

    private Sum sum(OverviewRow row) {
        List<OverviewShare> shares = row.parts().stream().flatMap(this::shares).toList();
        BigDecimal total =
                shares.stream().map(OverviewShare::sum).reduce(BigDecimal.ZERO, BigDecimal::add);
        // A premium reduction can be on a paper without a premium.
        if (total.signum() < 0) {
            shares = shares.stream().map(OverviewShare::asOpen).toList();
        }
        List<ValueFact> counted =
                shares.stream().flatMap(share -> share.counted().stream()).toList();
        List<ValueFact> open = shares.stream().flatMap(share -> share.open().stream()).toList();
        return new Sum(
                new OverviewSection(
                        PREFIX + row.id(),
                        PREFIX + row.id(),
                        counted.isEmpty() && !facts.documents().isEmpty()
                                ? Optional.empty()
                                : Optional.of(new Money(total, "CHF")),
                        Stream.concat(counted.stream(), open.stream())
                                .map(ValueFact::valueId)
                                .toList()),
                shares.stream().mapToInt(OverviewShare::unchecked).sum());
    }

    private Stream<OverviewShare> shares(Part part) {
        return data.papers(part.type()).stream()
                .map(paper -> {
                    OverviewShare share = OverviewShare.of(part, paper);
                    return isMaybeInTheSalary(part, paper) ? share.asOpen() : share;
                });
    }

    /** A purchase that the employer took from the salary has made the net salary lower already. */
    private boolean isMaybeInTheSalary(Part part, DocumentFact paper) {
        return part.type().equals(OverviewRow.PENSION_PURCHASE)
                && data.year() == 1970
                && FundPurchaseFormula.isMaybeCountedTwice(data, paper);
    }

    /** One section and the number of its values that are in no sum. */
    // holds content
    record Sum(OverviewSection section, int unchecked) {

        /** No paper of the year has a value for the section. */
        boolean isEmpty() {
            return section.valueIds().isEmpty();
        }

        /** Each value of the section is in the sum, so another year can be compared with it. */
        boolean isSure() {
            return section.total().isPresent();
        }

        /** 0 also without a sum, so ask {@link #isSure()} first. */
        BigDecimal francs() {
            return section.total().map(Money::amount).orElse(BigDecimal.ZERO);
        }

        @Override
        public String toString() {
            return "Sum[unchecked " + unchecked + "]";
        }
    }
}
