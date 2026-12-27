package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Who is person 1 and person 2 of the form (docs/spec/07, section 4.1).
 *
 * @param adults the one or two persons of the return
 * @param person1 empty as long as the user did not say it. The pack does not guess
 */
record Household(List<UUID> adults, Optional<UUID> person1) {

    private static final Set<String> ADULTS = Set.of("PRIMARY", "PARTNER");

    static List<UUID> adults(YearFacts facts) {
        return facts.persons().stream()
                .filter(person -> ADULTS.contains(person.role()))
                .map(PersonFact::personId)
                .toList();
    }

    static Household of(YearFacts facts, List<OwnEntry> entries) {
        List<UUID> adults = adults(facts);
        return new Household(adults, new OwnAnswers(entries, adults).person1());
    }

    /** Also true for a paper that names nobody: it can be of each adult. */
    static boolean isOfAdults(YearFacts facts, DocumentFact paper) {
        return Stream.concat(
                        paper.personId().stream(),
                        paper.values().stream().flatMap(value -> value.personId().stream()))
                .allMatch(adults(facts)::contains);
    }

    /** False only for the second person of a return with one adult. */
    boolean has(Who who) {
        return who != Who.TWO || adults.size() >= 2;
    }

    Match owns(Who who, DocumentFact document) {
        return owns(who, document.personId());
    }

    Match owns(Who who, DocumentFact document, ValueFact value) {
        return owns(who, value.personId().or(document::personId));
    }

    /** OPEN if nobody said whose value it is: then it can belong to each person of the return. */
    private Match owns(Who who, Optional<UUID> person) {
        if (who == Who.ANY) {
            return Match.YES;
        }
        if (!has(who)) {
            return Match.NO;
        }
        Optional<UUID> owner = person.filter(adults::contains);
        if (person1.isEmpty() || owner.isEmpty()) {
            return Match.OPEN;
        }
        return owner.equals(person1) == (who == Who.ONE) ? Match.YES : Match.NO;
    }
}
