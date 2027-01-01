package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.YearFacts;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The facts without the calculated values that only check a printed one. Both have the same field,
 * so a rule would count the amount of the paper twice.
 */
final class PrintedValues {

    private PrintedValues() {}

    static YearFacts of(YearFacts facts) {
        return new YearFacts(
                facts.year(),
                facts.persons(),
                facts.documents().stream().map(PrintedValues::of).toList());
    }

    /** A calculated value stays if the paper has no printed one. */
    static DocumentFact of(DocumentFact document) {
        Set<String> printed =
                document.values().stream()
                        .filter(value -> value.state() != ValueState.CALCULATED)
                        .map(ValueFact::fieldId)
                        .collect(Collectors.toSet());
        return new DocumentFact(
                document.documentId(),
                document.documentTypeId(),
                document.personId(),
                document.issuer(),
                document.issuerChecked(),
                document.values().stream()
                        .filter(value ->
                                value.state() != ValueState.CALCULATED
                                        || !printed.contains(value.fieldId()))
                        .toList());
    }
}
