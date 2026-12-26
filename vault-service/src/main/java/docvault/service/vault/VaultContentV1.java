package docvault.service.vault;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The content of the vault row (part 02, section 9).
 *
 * @param jurisdiction for example "CH-ZH"
 */
// holds content
public record VaultContentV1(
        Optional<String> name, Optional<String> jurisdiction, List<Person> persons) {

    /** What a person is in the household. The API has another "Role" already. */
    @Schema(name = "PersonRole")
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

    Set<UUID> personIds() {
        return persons.stream().map(Person::personId).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public String toString() {
        return "VaultContentV1[persons " + persons.size() + "]";
    }
}
