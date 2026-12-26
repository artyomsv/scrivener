package docvault.service.period;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.Pack;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Which papers of a year the user has checked (docs/spec/05, section 12.2). A paper is checked when
 * all its key values are. In a type without a key value each value counts.
 *
 * <p>A CALCULATED value counts as not checked until its inputs are known here
 * (artyomsv/scrivener#543).
 */
final class CheckedPapers {

    private CheckedPapers() {}

    static Set<UUID> of(Pack pack, YearFacts facts) {
        Map<String, Set<String>> keyFields = keyFields(pack);
        return facts.documents().stream()
                .filter(paper ->
                        isChecked(paper, keyFields.getOrDefault(paper.documentTypeId(), Set.of())))
                .map(DocumentFact::documentId)
                .collect(Collectors.toSet());
    }

    private static boolean isChecked(DocumentFact paper, Set<String> keyFields) {
        List<ValueFact> values =
                paper.values().stream()
                        .filter(value -> keyFields.isEmpty() || keyFields.contains(value.fieldId()))
                        .toList();
        return !values.isEmpty()
                && values.stream().allMatch(value -> value.state() == ValueState.CHECKED);
    }

    private static Map<String, Set<String>> keyFields(Pack pack) {
        Set<String> keyAmounts =
                pack.fields().stream()
                        .filter(FieldDef::keyAmount)
                        .map(FieldDef::id)
                        .collect(Collectors.toSet());
        return pack.documentTypes().stream()
                .collect(Collectors.toMap(DocumentTypeDef::id, type -> among(type, keyAmounts)));
    }

    private static Set<String> among(DocumentTypeDef type, Set<String> keyAmounts) {
        Set<String> fields = new HashSet<>(type.fieldIds());
        fields.retainAll(keyAmounts);
        return fields;
    }
}
