package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/** Whose paper it is, for the checklist (docs/spec/07, section 8.2). */
final class ChecklistOwners {

    private static final String CHILD = "CHILD";

    /** The persons of the year. Nobody else gets an item. */
    private final Map<UUID, String> here = new HashMap<>();

    /** Only to know what a person was who is no longer in the household. */
    private final Map<UUID, String> before = new HashMap<>();

    private final Optional<UUID> primary;

    ChecklistOwners(YearFacts facts, Optional<YearFacts> previous) {
        facts.persons().forEach(person -> here.put(person.personId(), person.role()));
        previous.stream()
                .flatMap(year -> year.persons().stream())
                .forEach(person -> before.put(person.personId(), person.role()));
        this.primary =
                facts.persons().stream()
                        .filter(person -> person.role().equals("PRIMARY"))
                        .map(PersonFact::personId)
                        .findFirst();
    }

    Optional<UUID> primary() {
        return primary;
    }

    /** One paper can hold amounts of several persons, for example the premiums of a family. */
    Stream<UUID> named(ChecklistRow row, DocumentFact paper) {
        return meant(row, paper).filter(here::containsKey);
    }

    /**
     * Such a paper can be of each person. A childcare paper that names only a parent is one too.
     */
    boolean namesNobody(ChecklistRow row, DocumentFact paper) {
        return meant(row, paper).findAny().isEmpty();
    }

    /** False for a paper of the year before that is only of persons who are gone. */
    boolean isOfSomebodyHere(ChecklistRow row, DocumentFact paper) {
        return namesNobody(row, paper) || named(row, paper).findAny().isPresent();
    }

    private Stream<UUID> meant(ChecklistRow row, DocumentFact paper) {
        return Stream.concat(
                        paper.personId().stream(),
                        paper.values().stream().flatMap(value -> value.personId().stream()))
                .distinct()
                .filter(person -> row.per() != ChecklistRow.Per.CHILD || isAChild(person));
    }

    /** A person that no year knows is no child here: better one question too many than none. */
    private boolean isAChild(UUID personId) {
        return CHILD.equals(here.getOrDefault(personId, before.getOrDefault(personId, CHILD)));
    }

    /**
     * @param expected a paper that names nobody can be the paper of each of them
     */
    List<Optional<UUID>> of(ChecklistRow row, DocumentFact paper, List<UUID> expected) {
        if (!row.hasPersons()) {
            return List.of(primary);
        }
        List<UUID> named = named(row, paper).toList();
        List<UUID> owners = named.isEmpty() ? expected : named;
        return owners.isEmpty() ? List.of(primary) : owners.stream().map(Optional::of).toList();
    }
}
