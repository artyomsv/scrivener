package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The things on one paper (docs/spec/07, section 9.1): each row of a list, or each person.
 *
 * @param type the short ID of the document type
 * @param each the values of each thing. Never empty, because a paper without a value must not get
 *     lost
 */
// holds content
record OverviewEntries(String type, DocumentFact paper, List<List<ValueFact>> each) {

    private static final Set<String> LISTS =
            Set.of("bank_interest_statement", "debt_statement", "life_insurance_value");

    /** A debt has none, so nothing proves that two rows are two debts. */
    static final List<String> NUMBERS = List.of("account_last4", "start_year", "end_year");

    /** Two persons can have it together, so their names prove nothing. */
    private static final Set<String> JOINT =
            Set.of("bank_tax_statement", "insurance_premium", "donation_receipt");

    /** The money is for a child, so the name of a parent does not say for which one. */
    private static final Set<String> FOR_A_CHILD =
            Set.of("family_allowance", "childcare_statement");

    OverviewEntries {
        each = each.isEmpty() ? List.of(paper.values()) : List.copyOf(each);
    }

    static OverviewEntries of(String type, DocumentFact paper) {
        List<ValueFact> all = paper.values();
        if (LISTS.contains(type)) {
            return new OverviewEntries(
                    type,
                    paper,
                    all.stream()
                            .map(ValueFact::row)
                            .distinct()
                            .map(row -> all.stream().filter(one -> one.row().equals(row)).toList())
                            .toList());
        }
        if (JOINT.contains(type)) {
            return new OverviewEntries(type, paper, List.of(all));
        }
        return new OverviewEntries(
                type, paper, owners(paper, all).distinct().map(owner -> of(paper, owner)).toList());
    }

    /** A word without a name is about the whole paper, for example the number of a bill. */
    private static List<ValueFact> of(DocumentFact paper, Optional<UUID> owner) {
        return paper.values().stream()
                .filter(value -> !isOfAPerson(value) || owner(paper, value).equals(owner))
                .toList();
    }

    boolean isJoint() {
        return JOINT.contains(type) || LISTS.contains(type);
    }

    /** True if the paper proves that each amount is there once, for one thing and one person. */
    boolean areProven(YearFacts facts) {
        return each.stream().allMatch(this::isOneThing) && (each.size() == 1 || areApart(facts));
    }

    private boolean isOneThing(List<ValueFact> thing) {
        return (type.equals("salary_certificate")
                        || thing.stream().map(ValueFact::fieldId).distinct().count()
                                == thing.size())
                && owners(paper, thing).distinct().count() <= 1;
    }

    /**
     * For persons, the names at the amounts decide and never the person of the paper: an amount
     * without a name can be the total of all of them.
     */
    private boolean areApart(YearFacts facts) {
        return LISTS.contains(type)
                ? NUMBERS.stream().anyMatch(field -> Set.copyOf(texts(field)).size() == each.size())
                : !SamePaper.isTwiceOn(facts, paper)
                        && (type.equals("daily_allowance")
                                || !owners(Household.adults(facts))
                                        .contains(Optional.<UUID>empty()));
    }

    /** The checked texts of a field. None if one of the things has no own text. */
    List<String> texts(String field) {
        List<String> texts = SamePaper.texts(paper, field);
        return texts.size() == each.size() ? texts : List.of();
    }

    /** Whose things are on the paper. Empty for one that can be of each person. */
    List<Optional<UUID>> owners(List<UUID> adults) {
        boolean isForAChild = FOR_A_CHILD.contains(type);
        return each.stream()
                .map(thing -> owners(paper, thing).findFirst().orElse(paper.personId()))
                .map(owner -> owner.filter(id -> !isForAChild || !adults.contains(id)))
                .toList();
    }

    private static Stream<Optional<UUID>> owners(DocumentFact paper, List<ValueFact> values) {
        return values.stream()
                .filter(OverviewEntries::isOfAPerson)
                .map(value -> owner(paper, value));
    }

    private static boolean isOfAPerson(ValueFact value) {
        return value.type() == ValueType.MONEY || value.personId().isPresent();
    }

    private static Optional<UUID> owner(DocumentFact paper, ValueFact value) {
        return value.personId().or(paper::personId);
    }

    @Override
    public String toString() {
        return "OverviewEntries[" + each.size() + "]";
    }
}
