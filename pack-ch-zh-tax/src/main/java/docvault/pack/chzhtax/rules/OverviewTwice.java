package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Finds a second paper of one issuer for the same section (docs/spec/07, section 9.1). Nobody knows
 * which paper is the right one, so none counts, if nothing proves that they are two things.
 */
final class OverviewTwice {

    /**
     * One of them is enough to tell two papers apart. Not a date: the certificate of the year has
     * another one than the receipt.
     */
    private static final List<String> NUMBERS =
            List.of(
                    "client_last4",
                    "account_last4",
                    "start_year",
                    "end_year",
                    "contract_last4",
                    "purchase_for_year",
                    "invoice_number",
                    "premium_kind",
                    "kind");

    /** Two equal readings are a hint that it is one thing, also if nobody checked them. */
    private static final List<String> OF_ONE_THING = List.of("invoice_number", "contract_last4");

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
                .filter(other -> !isAnotherPeriod(one.paper(), other.paper()))
                .anyMatch(other -> isPossible(one, other));
    }

    private boolean isPossible(Found one, Found other) {
        return IssuerName.canBeOne(
                        one.paper().issuer().orElse(""), other.paper().issuer().orElse(""))
                && !areOfTwoPersons(one, other)
                && NUMBERS.stream()
                        .allMatch(field ->
                                SamePaper.meet(
                                        one.entries().texts(field), other.entries().texts(field)));
    }

    private boolean areOfTwoPersons(Found one, Found other) {
        List<Optional<UUID>> first = one.entries().owners(adults);
        List<Optional<UUID>> second = other.entries().owners(adults);
        return !one.entries().isJoint()
                && !other.entries().isJoint()
                && !first.contains(Optional.<UUID>empty())
                && !second.contains(Optional.<UUID>empty())
                && !isCommon(first, second)
                && OF_ONE_THING.stream()
                        .noneMatch(field -> isCommon(read(one, field), read(other, field)));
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
    private static boolean isAnotherPeriod(DocumentFact one, DocumentFact other) {
        return isBefore(one, other) || isBefore(other, one);
    }

    private static boolean isBefore(DocumentFact first, DocumentFact second) {
        return day(first, "period_to")
                .anyMatch(end ->
                        day(second, "period_from").anyMatch(start -> end.compareTo(start) < 0));
    }

    private static Stream<String> day(DocumentFact paper, String field) {
        List<ValueFact> days = Paper.values(paper, field);
        return days.size() == 1 && StepCheck.areChecked(days)
                ? Stream.of(days.getFirst().text())
                : Stream.empty();
    }
}
