package docvault.pack.chzhtax.rules;

import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Optional;

/** The children of the household, for the rules C23, C30 and C31. */
final class Children {

    private Children() {}

    static List<PersonFact> of(YearFacts facts) {
        return facts.persons().stream().filter(person -> person.role().equals("CHILD")).toList();
    }

    /** The age that the child reaches in the tax year. Empty without a year of birth. */
    static Optional<Integer> age(YearFacts facts, PersonFact child) {
        return child.birthYear().map(born -> facts.year() - born);
    }
}
