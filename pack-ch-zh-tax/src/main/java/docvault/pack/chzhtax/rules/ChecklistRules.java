package docvault.pack.chzhtax.rules;

import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.ItemState;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Which papers of a year are here and which are missing (docs/spec/07, section 8). It does not look
 * at the year before.
 */
public final class ChecklistRules {

    static final String PREFIX = "ch-zh-tax.check.";

    /** The dates that must be in the tax year, as for the calculations (section 11). */
    private static final List<String> DATES =
            List.of("period_from", "period_to", "valid_from", "valid_to", "invoice_date", "date");

    private final YearFacts facts;
    private final Map<String, Set<String>> keyFields;

    private ChecklistRules(YearFacts facts, Map<String, Set<String>> keyFields) {
        this.facts = facts;
        this.keyFields = keyFields;
    }

    /**
     * The items in the order of the table.
     *
     * @param types all document types of the pack
     * @param fields all fields of the pack. They say which values are key values
     */
    public static List<ChecklistItem> items(
            YearFacts facts, List<DocumentTypeDef> types, List<FieldDef> fields) {
        Set<String> keyAmounts =
                fields.stream()
                        .filter(FieldDef::keyAmount)
                        .map(FieldDef::id)
                        .collect(Collectors.toSet());
        Map<String, Set<String>> keyFields =
                types.stream()
                        .collect(
                                Collectors.toMap(
                                        DocumentTypeDef::id,
                                        type ->
                                                type.fieldIds().stream()
                                                        .filter(keyAmounts::contains)
                                                        .collect(Collectors.toSet())));
        ChecklistRules rules = new ChecklistRules(facts, keyFields);
        return ChecklistRow.ALL.stream().flatMap(rules::items).toList();
    }

    private Stream<ChecklistItem> items(ChecklistRow row) {
        Map<ChecklistKey, List<DocumentFact>> items = new LinkedHashMap<>();
        expected(row).forEach(person -> items.put(key(person, ""), new ArrayList<>()));
        facts.documents().stream()
                .filter(paper -> isOf(row, paper))
                .forEach(paper ->
                        keys(row, paper)
                                .forEach(key ->
                                        items.computeIfAbsent(key, none -> new ArrayList<>())
                                                .add(paper)));
        return items.entrySet().stream().map(item -> item(row, item.getKey(), item.getValue()));
    }

    private static boolean isOf(ChecklistRow row, DocumentFact paper) {
        return row.types().stream().anyMatch(type -> PaperPart.isOf(paper, type));
    }

    /** At least one for a row that is expected once a year, also if nobody is known yet. */
    private List<Optional<UUID>> expected(ChecklistRow row) {
        if (!row.hasPersons()) {
            return row.expected().isEmpty() ? List.of() : List.of(primary());
        }
        return facts.persons().stream()
                .filter(person -> row.isExpectedOf(person, facts.year()))
                .map(person -> Optional.of(person.personId()))
                .toList();
    }

    private Optional<UUID> primary() {
        return facts.persons().stream()
                .filter(person -> person.role().equals("PRIMARY"))
                .map(PersonFact::personId)
                .findFirst();
    }

    private Stream<ChecklistKey> keys(ChecklistRow row, DocumentFact paper) {
        String issuer = row.hasIssuers() ? IssuerName.folded(paper.issuer().orElse("")) : "";
        List<Optional<UUID>> owners = row.hasPersons() ? owners(row, paper) : List.of(primary());
        return owners.stream().map(owner -> key(owner, issuer));
    }

    private static ChecklistKey key(Optional<UUID> person, String issuer) {
        return new ChecklistKey(person, issuer);
    }

    /** A paper that names nobody can be the paper of each expected person. */
    private List<Optional<UUID>> owners(ChecklistRow row, DocumentFact paper) {
        List<Optional<UUID>> named = named(row, paper).map(Optional::of).toList();
        if (!named.isEmpty()) {
            return named;
        }
        List<Optional<UUID>> expected = expected(row);
        return expected.isEmpty() ? List.of(primary()) : expected;
    }

    /** One paper can hold amounts of several persons, for example the premiums of a family. */
    private Stream<UUID> named(ChecklistRow row, DocumentFact paper) {
        return Stream.concat(
                        paper.personId().stream(),
                        paper.values().stream().flatMap(value -> value.personId().stream()))
                .distinct()
                .filter(person -> row.per() != ChecklistRow.Per.CHILD || isChild(person));
    }

    private boolean isChild(UUID personId) {
        return facts.persons().stream()
                .filter(person -> person.personId().equals(personId))
                .anyMatch(person -> person.role().equals("CHILD"));
    }

    private ChecklistItem item(ChecklistRow row, ChecklistKey key, List<DocumentFact> papers) {
        return new ChecklistItem(
                key.id(row),
                PREFIX + row.id(),
                state(row, papers),
                papers.stream().map(DocumentFact::documentId).toList(),
                /* seenInPreviousYear= */ false,
                shownPerson(row, key, papers),
                shownIssuer(row, papers));
    }

    /** The ID can hold the first person only because it needs one. The user must not read that. */
    private Optional<UUID> shownPerson(
            ChecklistRow row, ChecklistKey key, List<DocumentFact> papers) {
        if (!row.hasPersons()) {
            return Optional.empty();
        }
        return key.personId()
                .filter(person ->
                        expected(row).contains(key.personId())
                                || papers.stream()
                                        .flatMap(paper -> named(row, paper))
                                        .anyMatch(person::equals));
    }

    /** As it stands on the first paper. The others have the same name in another form. */
    private static Optional<String> shownIssuer(ChecklistRow row, List<DocumentFact> papers) {
        return row.hasIssuers()
                ? papers.stream()
                        .flatMap(paper -> paper.issuer().stream())
                        .filter(name -> !name.isBlank())
                        .findFirst()
                : Optional.empty();
    }

    private ItemState state(ChecklistRow row, List<DocumentFact> papers) {
        if (papers.isEmpty()) {
            return ItemState.MISSING;
        }
        return papers.stream().allMatch(paper -> isChecked(row, paper))
                ? ItemState.PRESENT
                : ItemState.TO_CHECK;
    }

    private boolean isChecked(ChecklistRow row, DocumentFact paper) {
        boolean hasOwner = !row.hasPersons() || named(row, paper).findAny().isPresent();
        List<ValueFact> values = keyValues(paper);
        return hasOwner
                && !values.isEmpty()
                && StepCheck.areChecked(values)
                && DATES.stream()
                        .noneMatch(date -> OtherYear.isAmong(List.of(paper), date, facts.year()));
    }

    /** All values of a type without a key value, for example of a medical bill. */
    private List<ValueFact> keyValues(DocumentFact paper) {
        Set<String> fields = keyFields.getOrDefault(paper.documentTypeId(), Set.of());
        return paper.values().stream()
                .filter(value -> fields.isEmpty() || fields.contains(value.fieldId()))
                .toList();
    }
}
