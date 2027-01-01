package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A line with one column that is the sum of one field over its papers.
 *
 * @param inputs which papers these are
 * @param field the short ID of the field with the amounts
 * @param question what a person must look at
 */
record PaperSum(LineInputs inputs, String field, Question question) implements Formula {

    /** Empty, or the key of a note. */
    interface Question {
        Optional<String> of(YearFacts facts, PaperValues papers);
    }

    static PaperSum of(String line, String field, Question question) {
        return new PaperSum(LineInputs.of(Inputs2026.ALL, line), field, question);
    }

    static PaperSum of(String line, String field) {
        return of(line, field, (facts, papers) -> Optional.empty());
    }

    @Override
    public String lineId() {
        return "ch-zh-tax.line." + inputs.line();
    }

    /** No amount as long as nobody can say which papers belong to the line. */
    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        PaperValues papers = PaperValues.of(inputs, facts, Household.of(facts, entries));
        List<ValueFact> amounts = papers.of(field);
        if (papers.open() || amounts.isEmpty()) {
            return Result.nothing();
        }
        if (!amounts.stream().map(ValueFact::money).allMatch(Steps::isUsable)) {
            return Result.unclear(IncomeTexts.AMOUNT_UNUSABLE);
        }
        Steps steps = new Steps();
        steps.roundedSum(amounts);
        Optional<String> doubt = question.of(facts, papers).or(() -> twice(facts, amounts));
        return new Result(steps.all(), doubt);
    }

    private Optional<String> twice(YearFacts facts, List<ValueFact> amounts) {
        List<DocumentFact> papers =
                facts.documents().stream()
                        .filter(document -> amounts.stream().anyMatch(document.values()::contains))
                        .toList();
        boolean isTwice =
                SamePaper.isAmong(papers)
                        || SamePaper.isAtAnotherLine(facts, papers, field)
                        || (inputs.line().startsWith("income.14")
                                && !inputs.line().equals("income.140")
                                && papers.stream()
                                        .anyMatch(paper -> SamePaper.isTwiceOn(paper, amounts)));
        return isTwice ? Optional.of(GuideNotes.PAPER_TWICE) : Optional.empty();
    }
}
