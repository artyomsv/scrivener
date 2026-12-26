package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.stream.Stream;

/** Finds a paper with a date outside the tax year. A paper without a date says nothing. */
final class OtherYear {

    private OtherYear() {}

    /** Looks only at the papers that have one of the counted values. */
    static boolean isAmong(YearFacts facts, List<ValueFact> counted, String... fields) {
        List<DocumentFact> papers =
                facts.documents().stream()
                        .filter(paper -> counted.stream().anyMatch(paper.values()::contains))
                        .toList();
        return Stream.of(fields).anyMatch(field -> isAmong(papers, field, facts.year()));
    }

    static boolean isAmong(List<DocumentFact> papers, String field, int year) {
        return papers.stream()
                .flatMap(paper -> Paper.values(paper, field).stream())
                .map(ValueFact::text)
                .anyMatch(date -> !date.startsWith(year + "-"));
    }
}
