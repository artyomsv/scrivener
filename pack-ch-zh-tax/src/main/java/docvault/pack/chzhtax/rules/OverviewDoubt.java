package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** Why a paper alone is in no sum of the overview (docs/spec/07, section 9.1). */
final class OverviewDoubt {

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
    private final List<UUID> adults;

    OverviewDoubt(YearFacts facts) {
        this.facts = facts;
        this.adults = Household.adults(facts);
    }

    boolean isAbout(Part part, DocumentFact paper) {
        return isOfAnotherYear(paper) || !isOfTheReturn(part, paper);
    }

    /** Also if nobody checked the date: it can be right. */
    private boolean isOfAnotherYear(DocumentFact paper) {
        return ChecklistRules.DATES.stream()
                .filter(date -> !date.equals("invoice_date"))
                .anyMatch(date -> OtherYear.isAmong(List.of(paper), date, facts.year()));
    }

    private boolean isOfTheReturn(Part part, DocumentFact paper) {
        return OF_ADULTS.contains(part.type())
                ? owners(part, paper).allMatch(this::isAdult)
                : PaperPart.whole(paper).isOfTheReturn(facts);
    }

    /** Rule C03: the allowance is of the person of its paper, also if the amount names a child. */
    private static Stream<Optional<UUID>> owners(Part part, DocumentFact paper) {
        return part.type().equals(FAMILY_ALLOWANCE)
                ? Stream.of(paper.personId())
                : part.fields().stream()
                        .flatMap(field -> Paper.values(paper, field).stream())
                        .map(value -> value.personId().or(paper::personId));
    }

    private boolean isKnown(UUID owner) {
        return facts.persons().stream().anyMatch(person -> person.personId().equals(owner));
    }

    /** An amount that names nobody can be of a child, if the household has one. */
    private boolean isAdult(Optional<UUID> owner) {
        return owner.map(this::isKnown).orElse(facts.persons().size() == adults.size());
    }
}
