package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.chzhtax.rules.SamePaper.Side;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Finds a second paper of one issuer for the same section (docs/spec/07, section 9.1). Nobody knows
 * which paper is the right one, so none counts, if nothing proves that they are two things.
 */
final class OverviewTwice {

    /** Papers of two types that can show the same money. */
    private static final Map<String, String> GROUPS =
            Map.of(
                    "bank_tax_statement", "bank",
                    "bank_interest_statement", "bank",
                    "debt_statement", "bank",
                    "health_premiums", "premium",
                    "insurance_premium", "premium");

    private final List<UUID> adults;

    OverviewTwice(List<UUID> adults) {
        this.adults = List.copyOf(adults);
    }

    /** One paper with what it gives to each section. */
    // holds content
    record Found(OverviewEntries entries, List<OverviewShare> shares) {

        DocumentFact paper() {
            return entries.paper();
        }

        private String group() {
            return GROUPS.getOrDefault(entries.type(), entries.type());
        }

        private List<String> sections() {
            return shares.stream()
                    .filter(OverviewShare::hasMoney)
                    .map(OverviewShare::section)
                    .toList();
        }

        @Override
        public String toString() {
            return "Found[]";
        }
    }

    boolean isAmong(List<Found> papers, Found one) {
        return papers.stream()
                .filter(other -> !other.paper().documentId().equals(one.paper().documentId()))
                .filter(other -> other.group().equals(one.group()))
                .filter(other -> isCommon(one.sections(), other.sections()))
                .anyMatch(other ->
                        SamePaper.canBeOne(side(one), side(other), areOfTwoPersons(one, other)));
    }

    private static Side side(Found found) {
        return new Side(found.paper(), found.entries()::texts);
    }

    /**
     * One number, and two answers. A bill that the overview of the insurer has already gives
     * nothing to the section, and a second paper with its number would add it again.
     */
    static boolean isSentOut(List<Found> papers, Found one) {
        return !one.sections().isEmpty()
                && papers.stream()
                        .filter(other -> other.shares().isEmpty())
                        .filter(other -> other.entries().type().equals(one.entries().type()))
                        .anyMatch(other -> SamePaper.isOneByNumber(one.paper(), other.paper()));
    }

    private boolean areOfTwoPersons(Found one, Found other) {
        List<Optional<UUID>> first = one.entries().owners(adults);
        List<Optional<UUID>> second = other.entries().owners(adults);
        return !one.entries().isJoint()
                && !other.entries().isJoint()
                && !first.contains(Optional.<UUID>empty())
                && !second.contains(Optional.<UUID>empty())
                && !isCommon(first, second);
    }

    private static boolean isCommon(Collection<?> one, Collection<?> other) {
        return one.stream().anyMatch(other::contains);
    }
}
