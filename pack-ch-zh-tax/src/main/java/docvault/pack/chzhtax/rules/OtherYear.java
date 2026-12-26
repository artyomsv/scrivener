package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import java.util.List;

/** Finds a paper with a date outside the tax year. A paper without a date says nothing. */
final class OtherYear {

    private OtherYear() {}

    static boolean isAmong(List<DocumentFact> papers, String field, int year) {
        return papers.stream()
                .flatMap(paper -> Paper.values(paper, field).stream())
                .map(ValueFact::text)
                .anyMatch(date -> !date.startsWith(year + "-"));
    }
}
