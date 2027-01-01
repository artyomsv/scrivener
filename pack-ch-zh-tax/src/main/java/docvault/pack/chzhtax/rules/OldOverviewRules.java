package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.Overview;
import docvault.pack.api.OverviewSection;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.OldOverviewRow.Part;
import docvault.pack.chzhtax.rules.OldOverviewTwice.Found;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The sums of a year (docs/spec/07, section 9.1). Only checked values are in a sum. */
public final class OldOverviewRules {

    static final String PREFIX = "ch-zh-tax.ov.";

    private final YearFacts facts;
    private final ReturnFacts data;
    private final OldOverviewDoubt doubt;
    private final OldOverviewTwice twice;

    private OldOverviewRules(YearFacts unsorted) {
        this.facts = SortedFacts.of(unsorted);
        this.data = new ReturnFacts(facts, List.of());
        this.doubt = new OldOverviewDoubt(facts);
        this.twice = new OldOverviewTwice(Household.adults(facts));
    }

    public static Overview of(YearFacts facts) {
        return new OldOverviewRules(facts).overview();
    }

    private Overview overview() {
        List<Sum> sums = OldOverviewRow.ALL.stream().map(this::sum).toList();
        return new Overview(
                sums.stream().map(Sum::section).toList(),
                sums.stream().mapToInt(Sum::unchecked).sum());
    }

    private Sum sum(OldOverviewRow row) {
        List<OldOverviewShare> shares =
                twice.open(row.parts().stream().flatMap(this::found).toList());
        BigDecimal total =
                shares.stream().map(OldOverviewShare::sum).reduce(BigDecimal.ZERO, BigDecimal::add);
        // A premium reduction can be on a paper without a premium.
        if (total.signum() < 0) {
            shares = shares.stream().map(OldOverviewShare::asOpen).toList();
        }
        List<ValueFact> counted =
                shares.stream().flatMap(share -> share.counted().stream()).toList();
        List<ValueFact> open = shares.stream().flatMap(share -> share.open().stream()).toList();
        return new Sum(
                new OverviewSection(
                        PREFIX + row.id(),
                        PREFIX + row.id(),
                        counted.isEmpty() ? Optional.empty() : Optional.of(new Money(total, "CHF")),
                        Stream.concat(counted.stream(), open.stream())
                                .map(ValueFact::valueId)
                                .toList()),
                shares.stream().mapToInt(OldOverviewShare::unchecked).sum());
    }

    private Stream<Found> found(Part part) {
        return data.papers(part.type()).stream()
                .map(paper -> {
                    OldOverviewShare share = OldOverviewShare.of(part, paper);
                    boolean isOpen = isMaybeInTheSalary(part, paper) || doubt.isAbout(part, paper);
                    return new Found(part, paper, isOpen ? share.asOpen() : share);
                });
    }

    /** A purchase that the employer took from the salary has made the net salary lower already. */
    private boolean isMaybeInTheSalary(Part part, DocumentFact paper) {
        return part.type().equals(OldOverviewRow.PENSION_PURCHASE)
                && FundPurchaseFormula.isMaybeCountedTwice(data, paper);
    }

    /** One section and the number of its values that are in no sum. */
    // holds content
    private record Sum(OverviewSection section, int unchecked) {

        @Override
        public String toString() {
            return "Sum[]";
        }
    }
}
