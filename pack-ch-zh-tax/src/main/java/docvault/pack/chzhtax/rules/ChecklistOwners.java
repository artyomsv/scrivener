package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Whose paper it is, for the checklist (docs/spec/07, section 8.2).
 *
 * @param facts the year of the checklist. Only its persons count, also for a paper of another year
 */
record ChecklistOwners(YearFacts facts) {

    Optional<UUID> primary() {
        return facts.persons().stream()
                .filter(person -> person.role().equals("PRIMARY"))
                .map(PersonFact::personId)
                .findFirst();
    }

    /** One paper can hold amounts of several persons, for example the premiums of a family. */
    Stream<UUID> named(ChecklistRow row, DocumentFact paper) {
        return everybody(paper).filter(person -> isPossible(row, person));
    }

    /** False if the paper names only persons that the year does not have. */
    boolean isOfSomebodyHere(DocumentFact paper) {
        List<UUID> all = everybody(paper).toList();
        return all.isEmpty()
                || facts.persons().stream().map(PersonFact::personId).anyMatch(all::contains);
    }

    private static Stream<UUID> everybody(DocumentFact paper) {
        return Stream.concat(
                        paper.personId().stream(),
                        paper.values().stream().flatMap(value -> value.personId().stream()))
                .distinct();
    }

    /** A person of the last year can be gone, and a childcare paper can name a parent. */
    private boolean isPossible(ChecklistRow row, UUID personId) {
        return facts.persons().stream()
                .filter(person -> person.personId().equals(personId))
                .anyMatch(person ->
                        row.per() != ChecklistRow.Per.CHILD || person.role().equals("CHILD"));
    }

    /**
     * @param expected a paper that names nobody can be the paper of each of them
     */
    List<Optional<UUID>> of(ChecklistRow row, DocumentFact paper, List<UUID> expected) {
        if (!row.hasPersons()) {
            return List.of(primary());
        }
        List<UUID> named = named(row, paper).toList();
        List<UUID> owners = named.isEmpty() ? expected : named;
        return owners.isEmpty() ? List.of(primary()) : owners.stream().map(Optional::of).toList();
    }
}
