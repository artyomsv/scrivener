package docvault.service.vault;

import docvault.service.web.FieldCode;
import docvault.service.web.Refusal;
import docvault.service.web.Sent;
import docvault.service.web.Texts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of PATCH /api/vault (docs/spec/03, section 9). A field that is not there changes
 * nothing, and one with null takes the stored value away.
 *
 * @param version the one that the person saw
 * @param persons the whole new list. A stored person who is not in it goes away
 */
// holds content
@Schema(requiredProperties = "version")
public record VaultChange(
        Integer version,
        @Schema(implementation = String.class, nullable = true) Sent<String> name,
        @Schema(implementation = String.class, nullable = true) Sent<String> jurisdiction,
        @Schema(type = SchemaType.ARRAY, implementation = PersonView.class, nullable = true)
                Sent<List<PersonView>> persons) {

    static final int MOST_PERSONS = 20;

    /** "CH" or "CH-ZH", as in the table of the sources (docs/spec/02, section 6.12). */
    private static final Pattern JURISDICTION = Pattern.compile("[A-Z]{2}(?:-[A-Z0-9]{1,3})?");

    /** What is wrong without a look at the vault. */
    void check() {
        if (version == null) {
            throw Refusal.ofField("version", FieldCode.REQUIRED);
        }
        boolean isEmpty =
                changesNothing("name", name) && changesNothing("jurisdiction", jurisdiction);
        if (isEmpty && persons == null) {
            throw Refusal.ofField("name", FieldCode.REQUIRED);
        }
        if (jurisdiction != null
                && jurisdiction
                        .value()
                        .flatMap(text -> Texts.line("jurisdiction", text))
                        .filter(text -> !JURISDICTION.matcher(text).matches())
                        .isPresent()) {
            throw Refusal.ofField("jurisdiction", FieldCode.WRONG_FORMAT);
        }
        if (persons != null) {
            checkPersons(wantedPersons());
        }
    }

    /** A text with nothing in it is the same as a missing one (docs/spec/03, section 1). */
    private static boolean changesNothing(String field, Sent<String> sent) {
        return sent == null
                || sent.value().filter(text -> Texts.line(field, text).isEmpty()).isPresent();
    }

    private List<PersonView> wantedPersons() {
        return persons.value().orElse(List.of());
    }

    private static void checkPersons(List<PersonView> persons) {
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
                after("name", name, now.name()),
                after("jurisdiction", jurisdiction, now.jurisdiction()),
                persons == null
                        ? now.persons()
                        : wantedPersons().stream().map(person -> person.read(known)).toList());
    }

    private static Optional<String> after(String field, Sent<String> sent, Optional<String> now) {
        return changesNothing(field, sent)
                ? now
                : sent.value().flatMap(text -> Texts.line(field, text));
    }

    @Override
    public String toString() {
        return "VaultChange";
    }
}
