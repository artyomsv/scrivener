package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds money that a section would count twice. The check is the one of the guide (docs/spec/07,
 * section 11, "Two papers, one amount"), and stricter for the person and the number of an account
 * (section 9.1). Nobody knows which paper is the right one, so none counts.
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

    /** Each account or insurance on a paper has its own. */
    private static final Set<String> PER_ENTRY = Set.of("account_last4", "start_year", "end_year");

    /**
     * The same one on two papers is one thing, also if the papers are of two persons. Nobody has to
     * check it for that: two equal readings are a hint, and the papers are only open.
     */
    private static final List<String> OF_ONE_THING = List.of("invoice_number", "contract_last4");

    /** Two persons can have it together, and each of them can have a paper of it. */
    private static final Set<String> JOINT =
            Set.of(
                    "bank_tax_statement",
                    "bank_interest_statement",
                    "debt_statement",
                    "life_insurance_value",
                    "insurance_premium",
                    "donation_receipt");

    /** The money is for a child, so the name of a parent does not say for which one. */
    private static final Set<String> FOR_A_CHILD =
            Set.of("family_allowance", "childcare_statement");

    private final List<UUID> adults;

    OverviewTwice(List<UUID> adults) {
        this.adults = List.copyOf(adults);
    }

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
    List<OverviewShare> open(List<Found> section) {
        return section.stream()
                .map(one ->
                        isTwiceOnItsPaper(one) || isOnAnotherPaper(one, section)
                                ? one.share().asOpen()
                                : one.share())
                .toList();
    }

    /** For example a part and the total, also of what comes off. */
    private boolean isTwiceOnItsPaper(Found one) {
        return one.money().stream()
                .collect(Collectors.groupingBy(ValueFact::fieldId))
                .values()
                .stream()
                .anyMatch(amounts -> isTwice(one, amounts));
    }

    private boolean isTwice(Found one, List<ValueFact> amounts) {
        String type = one.part().type();
        if (OverviewList.isOf(type)) {
            return OverviewList.of(type, one.paper()).isTwice(amounts);
        }
        // A tax statement has only totals, and a total is on a paper once.
        List<Optional<UUID>> persons = persons(one, amounts);
        return amounts.size() > 1
                && (type.equals("bank_tax_statement")
                        || persons.contains(Optional.<UUID>empty())
                        || Set.copyOf(persons).size() < persons.size());
    }

    private boolean isOnAnotherPaper(Found one, List<Found> section) {
        return section.stream()
                .filter(other -> !other.paper().documentId().equals(one.paper().documentId()))
                .filter(other -> isOneKind(one, other))
                .filter(other -> !isAnotherPeriod(one.paper(), other.paper()))
                .anyMatch(other -> isPossible(one, other));
    }

    /** What a paper does not say can be the same as on the other one. */
    private boolean isPossible(Found one, Found other) {
        String issuer = one.paper().issuer().orElse("");
        return IssuerName.canBeOne(issuer, other.paper().issuer().orElse(""))
                && (isOfOneThing(one, other) || canBeOfOnePerson(one, other))
                && Stream.of(NUMBERS)
                        .allMatch(field -> SamePaper.meet(texts(one, field), texts(other, field)));
    }

    private static boolean isOfOneThing(Found one, Found other) {
        return (JOINT.contains(one.part().type()) && JOINT.contains(other.part().type()))
                || OF_ONE_THING.stream()
                        .anyMatch(field ->
                                read(one, field).stream().anyMatch(read(other, field)::contains));
    }

    /** Two numbers that nobody could read are not the same one. */
    private static List<String> read(Found one, String field) {
        return Paper.values(one.paper(), field).stream()
                .filter(value ->
                        StepCheck.areChecked(List.of(value)) || SamePaper.text(value).isEmpty())
                .map(SamePaper::text)
                .toList();
    }

    private boolean canBeOfOnePerson(Found one, Found other) {
        List<Optional<UUID>> first = persons(one, one.money());
        List<Optional<UUID>> second = persons(other, other.money());
        return first.contains(Optional.<UUID>empty())
                || second.contains(Optional.<UUID>empty())
                || SamePaper.meet(first, second);
    }

    /** Empty for an amount that can be of each person. */
    private List<Optional<UUID>> persons(Found one, List<ValueFact> amounts) {
        boolean isForAChild = FOR_A_CHILD.contains(one.part().type());
        return amounts.stream()
                .map(value -> value.personId().or(one.paper()::personId))
                .map(person -> person.filter(id -> !isForAChild || !adults.contains(id)))
                .toList();
    }

    /** None if one account of the paper has no checked number: it can be each account. */
    private static List<String> texts(Found one, String field) {
        String type = one.part().type();
        boolean isOpen =
                PER_ENTRY.contains(field)
                        && OverviewList.isOf(type)
                        && !OverviewList.of(type, one.paper()).isNumbered(field);
        return isOpen ? List.of() : SamePaper.texts(one.paper(), field);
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
