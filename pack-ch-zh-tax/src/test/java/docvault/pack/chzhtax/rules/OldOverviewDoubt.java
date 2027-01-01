package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.OldOverviewTwice.Found;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** Whose paper and of which year: else it is in no sum (docs/spec/07, section 9.1). */
final class OldOverviewDoubt {

    private static final String FAMILY_ALLOWANCE = "family_allowance";

    /** Only the one or two persons of the return can have these amounts in it. */
    private static final Set<String> OF_ADULTS =
            Set.of(
                    "salary_certificate",
                    FAMILY_ALLOWANCE,
                    "daily_allowance",
                    "pillar3a_certificate",
                    OverviewRow.PENSION_PURCHASE,
                    "education_cost",
                    "donation_receipt");

    private final YearFacts facts;
    private final ReturnFacts data;
    private final List<UUID> adults;

    OldOverviewDoubt(YearFacts facts) {
        this.facts = facts;
        this.data = new ReturnFacts(facts, List.of());
        this.adults = Household.adults(facts);
    }

    boolean isAbout(Found found) {
        return isOfAnotherYear(found.paper()) || !isOfTheReturn(found) || isMaybeInTheSalary(found);
    }

    /** Also if nobody checked the date: it can be right. */
    private boolean isOfAnotherYear(DocumentFact paper) {
        return ChecklistRules.DATES.stream()
                .anyMatch(date -> OtherYear.isAmong(List.of(paper), date, facts.year()));
    }

    private boolean isOfTheReturn(Found found) {
        String type = found.entries().type();
        if (!OF_ADULTS.contains(type)) {
            return PaperPart.whole(found.paper()).isOfTheReturn(facts);
        }
        // Rule C03: the allowance is of the person of its paper, also if the amount names a child.
        Optional<UUID> holder = found.paper().personId();
        Stream<Optional<UUID>> owners =
                type.equals(FAMILY_ALLOWANCE)
                        ? Stream.of(holder)
                        : found.shares().stream()
                                .flatMap(OverviewShare::values)
                                .map(value -> value.personId().or(() -> holder));
        return owners.allMatch(this::isAdult);
    }

    /** An amount that names nobody can be of a child, if the household has one. */
    private boolean isAdult(Optional<UUID> owner) {
        return owner.map(adults::contains).orElse(facts.persons().size() == adults.size());
    }

    /** A purchase that the employer took from the salary has made the net salary lower already. */
    private boolean isMaybeInTheSalary(Found found) {
        return found.entries().type().equals(OverviewRow.PENSION_PURCHASE)
                && FundPurchaseFormula.isMaybeCountedTwice(data, found.paper());
    }
}
