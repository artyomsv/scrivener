package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Finds a second paper of one issuer for the same section (docs/spec/07, section 9.1). Nobody knows
 * which paper is the right one, so none counts, if nothing proves that they are two things.
 */
final class OverviewTwice {

    /**
     * What a thing has of its own. One that is equal keeps two papers open, whatever else is
     * different on them. Not a date, a kind or the year of a gap: they can be different on two
     * papers about one amount.
     */
    private static final List<String> NUMBERS =
            List.of(
                    "client_last4",
                    "account_last4",
                    "start_year",
                    "end_year",
                    "contract_last4",
                    "invoice_number");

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
                .filter(other -> !isBefore(one, other) && !isBefore(other, one))
                .anyMatch(other -> isPossible(one, other));
    }

    private boolean isPossible(Found one, Found other) {
        return IssuerName.canBeOne(
                        one.paper().issuer().orElse(""), other.paper().issuer().orElse(""))
                && (haveOneNumber(one, other)
                        || (!areOfTwoPersons(one, other) && !haveTwoNumbers(one, other)));
    }

    /** Two equal readings are a hint that it is one thing, also if nobody checked them. */
    private static boolean haveOneNumber(Found one, Found other) {
        return NUMBERS.stream().anyMatch(field -> isCommon(read(one, field), read(other, field)));
    }

    /** Two different numbers are a proof, but only if a person checked both. */
    private static boolean haveTwoNumbers(Found one, Found other) {
        return NUMBERS.stream()
                .anyMatch(field ->
                        !SamePaper.meet(one.entries().texts(field), other.entries().texts(field)));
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

    /** Two numbers that nobody could read are not the same one. */
    private static List<String> read(Found one, String field) {
        return Paper.values(one.paper(), field).stream()
                .map(SamePaper::text)
                .filter(text -> !text.isEmpty())
                .toList();
    }

    private static boolean isCommon(Collection<?> one, Collection<?> other) {
        return one.stream().anyMatch(other::contains);
    }

    /** Two jobs in one year. A certificate of the year and one of a month have a common day. */
    private static boolean isBefore(Found first, Found second) {
        List<String> ends = first.entries().texts("period_to");
        List<String> starts = second.entries().texts("period_from");
        return !ends.isEmpty()
                && !starts.isEmpty()
                && Collections.max(ends).compareTo(Collections.min(starts)) < 0;
    }
}
