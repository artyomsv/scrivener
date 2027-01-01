package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.Overview;
import docvault.pack.api.OverviewSection;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import docvault.pack.chzhtax.rules.OverviewTwice.Found;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The sums of a year (docs/spec/07, section 9.1). A paper counts only if the facts prove that each
 * of its amounts is there once, for one thing and one person. Else the whole paper is in no sum.
 */
public final class OverviewRules {

    static final String PREFIX = "ch-zh-tax.ov.";

    private final List<OverviewShare> counted = new ArrayList<>();
    private final List<OverviewShare> open = new ArrayList<>();
    private final List<Found> openPapers = new ArrayList<>();

    private OverviewRules(YearFacts facts) {
        OverviewDoubt doubt = new OverviewDoubt(facts);
        OverviewTwice twice = new OverviewTwice(Household.adults(facts));
        List<Found> papers = facts.documents().stream().flatMap(OverviewRules::found).toList();
        List<Found> proven =
                papers.stream()
                        .filter(paper -> paper.entries().areProven(Household.adults(facts)))
                        .filter(paper -> paper.shares().stream().allMatch(OverviewShare::isProven))
                        .filter(paper -> !doubt.isAbout(paper))
                        .toList();
        for (Found paper : papers) {
            boolean isCounted =
                    proven.contains(paper)
                            && !twice.isAmong(proven, paper)
                            && !OverviewTwice.isSentOut(papers, paper);
            (isCounted ? counted : open).addAll(paper.shares());
            if (!isCounted) {
                openPapers.add(paper);
            }
        }
    }

    public static Overview of(YearFacts facts) {
        return new OverviewRules(SortedFacts.of(facts)).overview();
    }

    /** One for each row of the table, in its order. */
    static List<OverviewSum> sums(YearFacts facts) {
        OverviewRules rules = new OverviewRules(SortedFacts.of(facts));
        return OverviewRow.ALL.stream()
                .map(row -> new OverviewSum(rules.section(row.id()), rules.isOpen(row)))
                .toList();
    }

    private boolean isOpen(OverviewRow row) {
        return openPapers.stream()
                .anyMatch(paper ->
                        row.parts().stream().anyMatch(part -> canGive(paper, row.id(), part)));
    }

    /**
     * Also if nobody read an amount for the section: the paper can have one. Only a checked word
     * sends it out.
     */
    private static boolean canGive(Found paper, String section, Part part) {
        boolean hasShare =
                paper.shares().stream().anyMatch(share -> share.section().equals(section));
        return part.type().equals(paper.entries().type()) && (hasShare || part.choices().isEmpty());
    }

    private static Stream<Found> found(DocumentFact paper) {
        return OverviewRow.ALL.stream()
                .flatMap(row -> row.parts().stream())
                .map(Part::type)
                .filter(type -> PaperPart.isOf(paper, type))
                .distinct()
                .map(type -> OverviewEntries.of(type, paper))
                .map(entries -> new Found(entries, shares(entries)));
    }

    private static List<OverviewShare> shares(OverviewEntries entries) {
        List<OverviewShare> shares = new ArrayList<>();
        for (OverviewRow row : OverviewRow.ALL) {
            row.parts().stream()
                    .filter(part -> part.type().equals(entries.type()))
                    .flatMap(part -> OverviewShare.of(row.id(), part, entries).stream())
                    .forEach(shares::add);
        }
        return shares;
    }

    private Overview overview() {
        return new Overview(
                OverviewRow.ALL.stream().map(row -> section(row.id())).toList(),
                open.stream().mapToInt(OverviewShare::unchecked).sum());
    }

    private OverviewSection section(String id) {
        List<OverviewShare> sum = in(id, counted).toList();
        BigDecimal total =
                sum.stream().map(OverviewShare::sum).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OverviewSection(
                PREFIX + id,
                PREFIX + id,
                sum.isEmpty() ? Optional.empty() : Optional.of(new Money(total, "CHF")),
                Stream.concat(
                                sum.stream().flatMap(OverviewShare::values),
                                in(id, open).flatMap(OverviewShare::open))
                        .map(ValueFact::valueId)
                        .toList());
    }

    private static Stream<OverviewShare> in(String id, List<OverviewShare> shares) {
        return shares.stream().filter(share -> share.section().equals(id));
    }
}
