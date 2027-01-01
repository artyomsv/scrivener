package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Finds money that a section would count twice. The check is the one of the guide (docs/spec/07,
 * section 11, "Two papers, one amount"). Nobody knows which paper is the right one, so none counts.
 */
final class OverviewTwice {

    /** One of them is enough to tell two papers of one issuer apart. */
    private static final String[] NUMBERS = {
        "client_last4",
        "account_last4",
        "start_year",
        "end_year",
        "contract_last4",
        "purchase_for_year",
        "invoice_number",
        "premium_kind",
        "kind",
        "date"
    };

    /** A paper of one of these types can show the money of another one of its section. */
    private static final Set<String> SHARED =
            Set.of(
                    "bank_tax_statement",
                    "bank_interest_statement",
                    "debt_statement",
                    "insurance_premium");

    /** The certificate of the year can hold the bill for the accident premium (C16). */
    private static final String ACCIDENT = "premiums_accident";

    /** Each amount is one account, debt or insurance. */
    private static final Set<String> LISTS =
            Set.of("bank_interest_statement", "debt_statement", "life_insurance_value");

    private OverviewTwice() {}

    /** What one paper gives to a section. */
    // holds content
    record Found(Part part, DocumentFact paper, OverviewShare share) {

        /** An amount of 0 and an open one make no sum too high. */
        private List<ValueFact> money() {
            return share.counted().stream().filter(ReturnFacts::isMoreThanZero).toList();
        }

        private Set<String> fields() {
            return money().stream().map(ValueFact::fieldId).collect(Collectors.toSet());
        }

        private boolean isShared() {
            return !money().isEmpty()
                    && (SHARED.contains(part.type())
                            || money().stream().anyMatch(value -> Paper.isField(value, ACCIDENT)));
        }

        @Override
        public String toString() {
            return "Found[]";
        }
    }

    /** The shares of a section, and each one that can be there twice is open. */
    static List<OverviewShare> open(List<Found> section) {
        return section.stream()
                .map(one ->
                        isTwiceOnItsPaper(one) || isOnAnotherPaper(one, section)
                                ? one.share().asOpen()
                                : one.share())
                .toList();
    }

    /** For example a part and the total. */
    private static boolean isTwiceOnItsPaper(Found one) {
        DocumentFact paper = one.paper();
        DocumentFact counted =
                new DocumentFact(
                        paper.documentId(),
                        paper.documentTypeId(),
                        paper.personId(),
                        paper.issuer(),
                        one.money());
        return !LISTS.contains(one.part().type())
                && one.part().fields().stream()
                        .anyMatch(field -> SamePaper.isTwiceOn(counted, field));
    }

    private static boolean isOnAnotherPaper(Found one, List<Found> section) {
        return section.stream()
                .filter(other -> !other.paper().documentId().equals(one.paper().documentId()))
                .filter(other -> isOneKind(one, other))
                .filter(other -> !isAnotherPeriod(one.paper(), other.paper()))
                .anyMatch(other -> SamePaper.isPossible(one.paper(), other.paper(), NUMBERS));
    }

    private static boolean isOneKind(Found one, Found other) {
        boolean sameField =
                one.part().type().equals(other.part().type())
                        && one.fields().stream().anyMatch(other.fields()::contains);
        return sameField || (one.isShared() && other.isShared());
    }

    /** Two jobs in one year. A certificate of the year and one of a month have a common day. */
    private static boolean isAnotherPeriod(DocumentFact one, DocumentFact other) {
        return isBefore(one, other) || isBefore(other, one);
    }

    private static boolean isBefore(DocumentFact first, DocumentFact second) {
        Optional<String> end = day(first, "period_to");
        Optional<String> start = day(second, "period_from");
        return end.isPresent() && start.isPresent() && end.get().compareTo(start.get()) < 0;
    }

    private static Optional<String> day(DocumentFact paper, String field) {
        List<ValueFact> days = Paper.values(paper, field);
        return days.size() == 1 && StepCheck.areChecked(days)
                ? Optional.of(days.getFirst().text())
                : Optional.empty();
    }
}
