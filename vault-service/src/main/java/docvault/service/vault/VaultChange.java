package docvault.service.vault;

import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import docvault.service.web.Texts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of PATCH /api/vault (docs/spec/03, section 9). A field that is not there changes
 * nothing. An empty name or place takes the stored one away.
 *
 * @param version the one that the person saw
 * @param persons the whole new list. A stored person who is not in it goes away
 */
// holds content
@Schema(requiredProperties = "version")
public record VaultChange(
        Integer version, String name, String jurisdiction, List<PersonView> persons) {

    static final int MOST_PERSONS = 20;

    /** "CH" or "CH-ZH", as in the table of the sources (docs/spec/02, section 6.12). */
    private static final Pattern JURISDICTION = Pattern.compile("[A-Z]{2}(?:-[A-Z0-9]{1,3})?");

    /** What is wrong without a look at the vault. */
    void check() {
        if (version == null) {
            throw Refusal.ofField("version", FieldCode.REQUIRED);
        }
        if (name == null && jurisdiction == null && persons == null) {
            throw Refusal.ofField("name", FieldCode.REQUIRED);
        }
        Texts.line("name", name);
        if (cleanJurisdiction().filter(text -> !JURISDICTION.matcher(text).matches()).isPresent()) {
            throw Refusal.ofField("jurisdiction", FieldCode.WRONG_FORMAT);
        }
        if (persons != null) {
            checkPersons();
        }
    }

    private Optional<String> cleanJurisdiction() {
        return Texts.line("jurisdiction", jurisdiction);
    }

    private void checkPersons() {
        if (persons.size() > MOST_PERSONS) {
            throw Refusal.ofField("persons", FieldCode.TOO_LARGE);
        }
        if (persons.stream().anyMatch(Objects::isNull)) {
            throw Refusal.ofField("persons", FieldCode.REQUIRED);
        }
        persons.forEach(PersonView::check);
        List<UUID> ids =
                persons.stream().map(PersonView::personId).filter(Objects::nonNull).toList();
        if (Set.copyOf(ids).size() < ids.size()) {
            throw Refusal.ofField("persons", FieldCode.NOT_ALLOWED);
        }
    }

    /**
     * The content of the next version. Refuses the ID of a person whom this vault does not have.
     */
    VaultContentV1 after(VaultContentV1 now) {
        Set<UUID> known = now.personIds();
        return new VaultContentV1(
                name == null ? now.name() : Texts.line("name", name),
                jurisdiction == null ? now.jurisdiction() : cleanJurisdiction(),
                persons == null
                        ? now.persons()
                        : persons.stream().map(person -> person.read(known)).toList());
    }

    @Override
    public String toString() {
        return "VaultChange";
    }
}
