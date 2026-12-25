package docvault.service.vault;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The content of the vault row (part 02, section 9).
 *
 * @param jurisdiction for example "CH-ZH"
 */
// holds content
public record VaultContentV1(
        Optional<String> name, Optional<String> jurisdiction, List<Person> persons) {

    /** What a person is in the household. */
    public enum Role {
        PRIMARY,
        PARTNER,
        CHILD,
        OTHER
    }

    /** One person of the household. */
    // holds content
    public record Person(UUID personId, String name, Role role, Optional<Integer> birthYear) {

        public Person {
            Objects.requireNonNull(personId);
            Objects.requireNonNull(name);
            Objects.requireNonNull(role);
            Objects.requireNonNull(birthYear);
        }

        @Override
        public String toString() {
            return "Person[" + personId + "]";
        }
    }

    public VaultContentV1 {
        Objects.requireNonNull(name);
        Objects.requireNonNull(jurisdiction);
        persons = List.copyOf(persons);
    }

    @Override
    public String toString() {
        return "VaultContentV1[persons " + persons.size() + "]";
    }
}
