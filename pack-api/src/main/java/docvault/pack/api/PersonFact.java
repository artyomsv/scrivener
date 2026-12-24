package docvault.pack.api;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** A person of the household. The role is a word of the specification README, section 9.9. */
// holds content
public record PersonFact(UUID personId, String role, Optional<Integer> birthYear) {

    static final Set<String> ROLES = Set.of("PRIMARY", "PARTNER", "CHILD", "OTHER");

    public PersonFact {
        Objects.requireNonNull(personId, "personId");
        Rules.text(role, "role");
        Objects.requireNonNull(birthYear, "birthYear");
        Rules.check(ROLES.contains(role), "role is not a known word");
    }

    @Override
    public String toString() {
        return "PersonFact[" + personId + "]";
    }
}
