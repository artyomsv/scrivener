package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.OldOverviewRow.Part;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** Why a paper alone is in no sum of the overview (docs/spec/07, section 9.1). */
final class OldOverviewDoubt {

    private static final String FAMILY_ALLOWANCE = "family_allowance";

    /** Only the one or two persons of the return can have these amounts in it. */
    private static final Set<String> OF_ADULTS =
            Set.of(
                    "salary_certificate",
                    FAMILY_ALLOWANCE,
                    "daily_allowance",
                    "pillar3a_certificate",
                    OldOverviewRow.PENSION_PURCHASE,
                    "education_cost",
                    "donation_receipt");

    private final YearFacts facts;
    private final List<UUID> adults;

    OldOverviewDoubt(YearFacts facts) {
        this.facts = facts;
        this.adults = Household.adults(facts);
    }

    boolean isAbout(Part part, DocumentFact paper) {
        return isOfAnotherYear(paper) || !isOfTheReturn(part, paper);
    }

    /** Also if nobody checked the date: it can be right. */
    private boolean isOfAnotherYear(DocumentFact paper) {
        return ChecklistRules.DATES.stream()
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

    /** An amount that names nobody can be of a child, if the household has one. */
    private boolean isAdult(Optional<UUID> owner) {
        return owner.map(adults::contains).orElse(facts.persons().size() == adults.size());
    }
}
