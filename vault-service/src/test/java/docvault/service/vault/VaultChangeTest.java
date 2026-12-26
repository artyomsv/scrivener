package docvault.service.vault;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.vault.VaultContentV1.Person;
import docvault.service.vault.VaultContentV1.Role;
import docvault.service.web.ErrorCode;
import docvault.service.web.FieldCode;
import docvault.service.web.FieldFault;
import docvault.service.web.Refusal;
import docvault.service.web.Sent;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The rules for the body of PATCH /api/vault, and what it makes of the stored content. */
@Covers("FR-13")
class VaultChangeTest {

    private static final Person STORED =
            new Person(UUID.randomUUID(), "TEST-stored", Role.PRIMARY, Optional.of(1970));

    private static final VaultContentV1 NOW =
            new VaultContentV1(Optional.of("TEST-vault"), Optional.of("CH-ZH"), List.of(STORED));

    @Test
    void aFieldThatIsNotThereStays() {
        assertEquals(
                new VaultContentV1(Optional.of("TEST-new"), NOW.jurisdiction(), NOW.persons()),
                after(new VaultChange(1, Sent.of("  TEST-new "), null, null)));
        assertEquals(
                new VaultContentV1(NOW.name(), Optional.of("CH"), NOW.persons()),
                after(new VaultChange(1, null, Sent.of("CH"), null)));
    }

    @Test
    void nullTakesTheValueAway() {
        assertEquals(
                new VaultContentV1(Optional.empty(), Optional.empty(), List.of()),
                after(new VaultChange(1, Sent.nothing(), Sent.nothing(), Sent.nothing())));
        assertEquals(
                new VaultContentV1(NOW.name(), NOW.jurisdiction(), List.of()),
                after(new VaultChange(1, null, null, Sent.of(List.of()))));
    }

    /** An empty text is the same as a missing one. */
    @Test
    void anEmptyTextChangesNothing() {
        assertEquals(
                new VaultContentV1(NOW.name(), NOW.jurisdiction(), List.of()),
                after(new VaultChange(1, Sent.of(" "), Sent.of(""), Sent.of(List.of()))));
        assertFault(
                "name", FieldCode.REQUIRED, new VaultChange(1, Sent.of(" "), Sent.of(""), null));
    }

    @Test
    void aStoredPersonKeepsItsIdAndANewOneGetsARandomOne() {
        PersonView same = new PersonView(STORED.personId(), "TEST-renamed", Role.OTHER, null);
        PersonView first = new PersonView(null, " TEST-child ", Role.CHILD, 1970);

        List<Person> persons = after(with(List.of(first, same, first))).persons();

        assertEquals(
                new Person(STORED.personId(), "TEST-renamed", Role.OTHER, Optional.empty()),
                persons.get(1));
        assertEquals("TEST-child", persons.getFirst().name());
        assertNotEquals(persons.getFirst().personId(), persons.getLast().personId());
        assertEquals(3, contentOf(persons).personIds().size());
    }

    private static VaultContentV1 contentOf(List<Person> persons) {
        return new VaultContentV1(Optional.empty(), Optional.empty(), persons);
    }

    @Test
    void anUnknownPersonIsNotFound() {
        PersonView unknown = new PersonView(UUID.randomUUID(), "TEST-other", Role.OTHER, null);
        VaultChange change = with(unknown);

        Refusal refusal = assertThrows(Refusal.class, () -> after(change));

        assertEquals(ErrorCode.NOT_FOUND, refusal.code());
        assertEquals(List.of(), refusal.fields());
    }

    @Test
    void theVersionAndOneFieldMustBeThere() {
        assertFault(
                "version",
                FieldCode.REQUIRED,
                new VaultChange(null, Sent.of("TEST-name"), null, null));
        assertFault("name", FieldCode.REQUIRED, new VaultChange(1, null, null, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ch", "CHE", "CH-", "CH-ZURI", "CH-zh", "CH ZH", "-ZH", "CH-ZH-1"})
    void aPlaceHasTheFormOfTheSources(String place) {
        assertFault(
                "jurisdiction",
                FieldCode.WRONG_FORMAT,
                new VaultChange(1, null, Sent.of(place), null));
    }

    @Test
    void aNameHasAtMostTwoHundredCharacters() {
        assertDoesNotThrow(() -> new VaultChange(1, Sent.of("a".repeat(200)), null, null).check());
        assertFault(
                "name",
                FieldCode.TOO_LONG,
                new VaultChange(1, Sent.of("a".repeat(201)), null, null));
        assertFault("name", FieldCode.TOO_LONG, with(person("a".repeat(201), Role.CHILD, null)));
        assertFault("name", FieldCode.WRONG_FORMAT, with(person("TEST\n1", Role.CHILD, null)));
    }

    @Test
    void aVaultHasAtMostTwentyPersons() {
        PersonView one = person("TEST-person", Role.CHILD, null);
        assertDoesNotThrow(() -> with(Collections.nCopies(20, one)).check());
        assertFault("persons", FieldCode.TOO_LARGE, with(Collections.nCopies(21, one)));
    }

    @Test
    void eachPersonHasANameAndARole() {
        assertFault("name", FieldCode.REQUIRED, with(person(null, Role.CHILD, null)));
        assertFault("name", FieldCode.REQUIRED, with(person("  ", Role.CHILD, null)));
        assertFault("role", FieldCode.REQUIRED, with(person("TEST-person", null, null)));
        assertFault(
                "persons",
                FieldCode.REQUIRED,
                with(Arrays.asList(person("TEST-person", Role.CHILD, null), null)));
    }

    @ParameterizedTest
    @CsvSource({"1899, TOO_SMALL", "1900, ", "2100, ", "2101, TOO_LARGE"})
    void theYearOfBirthIsAYear(int year, FieldCode fault) {
        VaultChange change = with(person("TEST-person", Role.CHILD, year));
        if (fault == null) {
            assertDoesNotThrow(change::check);
        } else {
            assertFault("birthYear", fault, change);
        }
    }

    @Test
    void nobodyIsTwiceInTheList() {
        PersonView one = PersonView.of(STORED);
        assertFault("persons", FieldCode.NOT_ALLOWED, with(List.of(one, one)));
    }

    /** They can come into a message of a fault, and so into a log. */
    @Test
    void noTextShowsTheContent() {
        PersonView person = person("CANARY-person", Role.CHILD, 1970);
        VaultChange change =
                new VaultChange(
                        1, Sent.of("CANARY-name"), Sent.of("CH-ZH"), Sent.of(List.of(person)));
        VaultContentV1 content = change.after(NOW);
        VaultView view =
                new VaultView(
                                UUID.randomUUID(),
                                VaultState.ACTIVE,
                                1,
                                List.of(),
                                null,
                                null,
                                null,
                                null,
                                null)
                        .with(content);
        for (Object one : List.of(person, change, content, view)) {
            assertFalse(one.toString().contains("CANARY-"), one::toString);
            assertFalse(one.toString().contains("CH-ZH"), one::toString);
        }
    }

    private static VaultContentV1 after(VaultChange change) {
        change.check();
        return change.after(NOW);
    }

    private static PersonView person(String name, Role role, Integer year) {
        return new PersonView(null, name, role, year);
    }

    private static VaultChange with(PersonView person) {
        return with(List.of(person));
    }

    private static VaultChange with(List<PersonView> persons) {
        return new VaultChange(1, null, null, Sent.of(persons));
    }

    private static void assertFault(String field, FieldCode code, VaultChange change) {
        Refusal refusal = assertThrows(Refusal.class, change::check);
        assertEquals(ErrorCode.INVALID_FIELD, refusal.code());
        assertEquals(List.of(new FieldFault(field, code)), refusal.fields());
    }
}
