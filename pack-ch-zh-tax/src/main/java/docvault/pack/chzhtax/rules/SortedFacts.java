package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.Comparator;
import java.util.List;

/**
 * The same facts in another order must give the same guide, so the order comes from the IDs. A
 * printed value stands without the calculated one that checks it.
 */
final class SortedFacts {

    private SortedFacts() {}

    static YearFacts of(YearFacts facts) {
        return new YearFacts(
                facts.year(),
                facts.persons().stream()
                        .sorted(Comparator.comparing(PersonFact::personId))
                        .toList(),
                PrintedValues.of(facts).documents().stream()
                        .sorted(Comparator.comparing(DocumentFact::documentId))
                        .map(SortedFacts::of)
                        .toList());
    }

    static List<OwnEntry> of(List<OwnEntry> entries) {
        return entries.stream().sorted(Comparator.comparing(OwnEntry::fieldId)).toList();
    }

    private static DocumentFact of(DocumentFact document) {
        return new DocumentFact(
                document.documentId(),
                document.documentTypeId(),
                document.personId(),
                document.issuer(),
                document.issuerChecked(),
                document.values().stream()
                        .sorted(Comparator.comparing(ValueFact::valueId))
                        .toList());
    }
}
