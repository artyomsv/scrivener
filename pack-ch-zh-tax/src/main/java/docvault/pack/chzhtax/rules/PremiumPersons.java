package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Whose premiums belong to the return (docs/spec/07, section 11, C16). An adult child and a
 * supported person count only with their deduction, because only then the limit is higher too.
 */
final class PremiumPersons {

    private final YearFacts facts;
    private final OwnAnswers answers;

    PremiumPersons(YearFacts facts, List<OwnEntry> entries) {
        this.facts = facts;
        this.answers = new OwnAnswers(entries, Household.adults(facts));
    }

    /** A paper that names nobody counts, because a family can have one insurance together. */
    boolean areOfTheReturn(DocumentFact paper) {
        return Stream.concat(
                        paper.personId().stream(),
                        paper.values().stream().flatMap(value -> value.personId().stream()))
                .allMatch(this::isOfTheReturn);
    }

    private boolean isOfTheReturn(UUID personId) {
        return facts.persons().stream()
                .filter(person -> person.personId().equals(personId))
                .anyMatch(this::hasDeduction);
    }

    private boolean hasDeduction(PersonFact person) {
        return switch (person.role()) {
            case "CHILD" ->
                    (Fault.is("premium") || !ChildUpkeep.of(answers).isNotPaid(person.personId()))
                            && (PaperPart.isUnderAge(person, facts.year())
                                    || areAdultsInEducation());
            case "OTHER" -> isSupported();
            default -> Household.adults(facts).contains(person.personId());
        };
    }

    /** Nobody says which of the adult children are in education, so it must be all of them. */
    private boolean areAdultsInEducation() {
        long adults =
                facts.persons().stream()
                        .filter(person -> person.role().equals("CHILD"))
                        .filter(child -> !PaperPart.isUnderAge(child, facts.year()))
                        .count();
        return answers.text("adult_children_in_education")
                .filter(number -> Long.parseLong(number) >= adults)
                .isPresent();
    }

    private boolean isSupported() {
        long others =
                facts.persons().stream().filter(person -> person.role().equals("OTHER")).count();
        return others == 1
                && answers.amount("line_374")
                        .map(Money::amount)
                        .filter(amount -> amount.signum() > 0)
                        .isPresent();
    }
}
