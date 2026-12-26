package docvault.service.vault;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.web.ErrorCode;
import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import docvault.service.web.Texts;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * One person of the household in a request and in an answer (docs/spec/03, section 9).
 *
 * @param personId missing for a new person
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(
        name = "Person",
        requiredProperties = {"name", "role"})
public record PersonView(UUID personId, String name, VaultContentV1.Role role, Integer birthYear) {

    // docs/spec/03, section 8
    private static final int FIRST_YEAR = 1900;
    private static final int LAST_YEAR = 2100;

    static PersonView of(Person person) {
        return new PersonView(
                person.personId(), person.name(), person.role(), person.birthYear().orElse(null));
    }

    /** What is wrong without a look at the vault. */
    void check() {
        cleanName();
        if (role == null) {
            throw Refusal.ofField("role", FieldCode.REQUIRED);
        }
        if (birthYear != null && birthYear < FIRST_YEAR) {
            throw Refusal.ofField("birthYear", FieldCode.TOO_SMALL);
        }
        if (birthYear != null && birthYear > LAST_YEAR) {
            throw Refusal.ofField("birthYear", FieldCode.TOO_LARGE);
        }
    }

    private String cleanName() {
        return Texts.line("name", name)
                .orElseThrow(() -> Refusal.ofField("name", FieldCode.REQUIRED));
    }

    /**
     * The person to store.
     *
     * @param known the persons that the vault has now
     */
    Person read(Set<UUID> known) {
        if (personId != null && !known.contains(personId)) {
            throw new Refusal(ErrorCode.NOT_FOUND);
        }
        return new Person(
                personId == null ? UUID.randomUUID() : personId,
                cleanName(),
                role,
                Optional.ofNullable(birthYear));
    }

    @Override
    public String toString() {
        return "PersonView[" + personId + "]";
    }
}
