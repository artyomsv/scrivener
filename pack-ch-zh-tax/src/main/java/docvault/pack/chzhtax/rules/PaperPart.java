package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * What gives one entry in a list of the form: a paper, or one account or debt on it.
 *
 * @param row empty for the values that name no row
 * @param values also none, because a paper without a value must not get lost
 */
record PaperPart(DocumentFact document, Optional<Integer> row, List<ValueFact> values) {

    private static final String PACK = "ch-zh-tax.";

    private static final Set<String> ADULTS = Set.of("PRIMARY", "PARTNER");

    private static final int ADULT_AGE = 18;

    PaperPart {
        values = List.copyOf(values);
    }

    static boolean isOf(DocumentFact document, String type) {
        return document.documentTypeId().equals(PACK + type);
    }

    static PaperPart whole(DocumentFact document) {
        return new PaperPart(document, Optional.empty(), document.values());
    }

    /**
     * @param fields only a row with one of these is a part
     */
    static List<PaperPart> rows(DocumentFact document, String... fields) {
        List<ValueFact> values =
                Stream.of(fields).flatMap(field -> values(document.values(), field)).toList();
        List<PaperPart> parts =
                values.stream()
                        .map(ValueFact::row)
                        .distinct()
                        .sorted(Comparator.comparing(row -> row.orElse(Integer.MIN_VALUE)))
                        .map(row -> new PaperPart(document, row, inRow(values, row)))
                        .toList();
        return parts.isEmpty() ? List.of(whole(document)) : parts;
    }

    private static List<ValueFact> inRow(List<ValueFact> values, Optional<Integer> row) {
        return values.stream().filter(value -> value.row().equals(row)).toList();
    }

    List<ValueFact> values(String field) {
        return values(values, field).toList();
    }

    private static Stream<ValueFact> values(List<ValueFact> values, String field) {
        return values.stream().filter(value -> value.fieldId().equals(PACK + field));
    }

    /** The contract of a pack (T-PAC-01) permits no hyphen in an ID. */
    String id() {
        String paper = document.documentId().toString().replace('-', '_');
        return paper + row.map(number -> "." + number).orElse("");
    }

    /**
     * The adults and their children under age declare together. An older child and a supported
     * person declare their own assets (guide 2026, page 24). A paper that names nobody counts,
     * because a couple can have an account together.
     */
    boolean isOfTheReturn(YearFacts facts) {
        return Stream.concat(
                        document.personId().stream(),
                        values.stream().flatMap(value -> value.personId().stream()))
                .allMatch(person -> declaresHere(person, facts));
    }

    private static boolean declaresHere(UUID personId, YearFacts facts) {
        return facts.persons().stream()
                .filter(person -> person.personId().equals(personId))
                .anyMatch(person ->
                        ADULTS.contains(person.role())
                                || (person.role().equals("CHILD")
                                        && isUnderAge(person, facts.year())));
    }

    private static boolean isUnderAge(PersonFact child, int year) {
        return child.birthYear().filter(born -> year - born < ADULT_AGE).isPresent();
    }
}
