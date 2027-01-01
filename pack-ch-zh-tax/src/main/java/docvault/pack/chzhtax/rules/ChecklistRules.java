package docvault.pack.chzhtax.rules;

import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.ItemState;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Which papers of a year are here and which are missing (docs/spec/07, section 8). */
public final class ChecklistRules {

    static final String PREFIX = "ch-zh-tax.check.";

    /** The dates that must be in the tax year, as for the calculations (section 11). */
    static final List<String> DATES =
            List.of("period_from", "period_to", "valid_from", "valid_to", "invoice_date", "date");

    private final YearFacts facts;
    private final ChecklistKeys keys;
    private final ChecklistOwners owners;
    private final Map<String, Set<String>> keyFields;

    private ChecklistRules(
            YearFacts facts, Optional<YearFacts> previous, Map<String, Set<String>> keyFields) {
        this.facts = facts;
        this.keys = new ChecklistKeys(facts, previous);
        this.owners = keys.owners();
        this.keyFields = keyFields;
    }

    /**
     * The items in the order of the table.
     *
     * @param previous the year before. Empty when nothing is known about it
     * @param types all document types of the pack
     * @param fields all fields of the pack. They say which values are key values
     */
    public static List<ChecklistItem> items(
            YearFacts facts,
            Optional<YearFacts> previous,
            List<DocumentTypeDef> types,
            List<FieldDef> fields) {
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
        ChecklistRules rules = new ChecklistRules(PrintedValues.of(facts), previous, keyFields);
        return ChecklistRow.ALL.stream().flatMap(rules::items).toList();
    }

    /** The text key of each row, also of one that shows only what is missing. */
    public static Set<String> nameKeys() {
        return ChecklistRow.ALL.stream()
                .map(row -> PREFIX + row.id())
                .collect(Collectors.toUnmodifiableSet());
    }

    private Stream<ChecklistItem> items(ChecklistRow row) {
        Map<ChecklistKey, List<DocumentFact>> papers = keys.papers(row);
        Map<ChecklistKey, List<DocumentFact>> before = keys.papersBefore(row);
        return keys.all(row).stream()
                .map(key ->
                        item(
                                row,
                                key,
                                papers.getOrDefault(key, List.of()),
                                before.getOrDefault(key, List.of())));
    }

    private ChecklistItem item(
            ChecklistRow row,
            ChecklistKey key,
            List<DocumentFact> papers,
            List<DocumentFact> before) {
        List<DocumentFact> both = Stream.concat(papers.stream(), before.stream()).toList();
        return new ChecklistItem(
                key.id(row),
                PREFIX + row.id(),
                state(row, papers),
                papers.stream().map(DocumentFact::documentId).toList(),
                !before.isEmpty(),
                shownPerson(row, key, both),
                shownIssuer(row, both));
    }

    /** The ID can hold the first person only because it needs one. The user must not read that. */
    private Optional<UUID> shownPerson(
            ChecklistRow row, ChecklistKey key, List<DocumentFact> papers) {
        if (!row.hasPersons()) {
            return Optional.empty();
        }
        return key.personId()
                .filter(person ->
                        keys.persons(row).contains(person)
                                || papers.stream()
                                        .flatMap(paper -> owners.named(row, paper))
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
        boolean hasOwner = !row.hasPersons() || owners.named(row, paper).findAny().isPresent();
        List<ValueFact> values = keyValues(paper);
        return hasOwner
                && (paper.issuerChecked() || !row.needsIssuers())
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
