package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The lines 601 to 604: the sum of what the papers of the year show. */
record PremiumPapers(LineInputs inputs) implements Formula {

    @Override
    public String lineId() {
        return "ch-zh-tax.line." + inputs.line();
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        List<ValueFact> paid = new ArrayList<>();
        for (DocumentFact document : facts.documents()) {
            for (Paper paper : inputs.papers()) {
                List<ValueFact> values = paper.isOf(document) ? paper.values(document) : List.of();
                List<Match> matches =
                        paper.choices().stream().map(choice -> choice.match(document)).toList();
                if (values.isEmpty() || matches.contains(Match.NO)) {
                    continue;
                }
                if (!isDecided(paper, document, matches)) {
                    return new Result(List.of(), Optional.empty());
                }
                paid.addAll(values);
            }
        }
        if (!ReturnFacts.areUsable(paid)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        if (paid.isEmpty()) {
            return new Result(List.of(), Optional.empty());
        }
        Steps steps = new Steps();
        steps.round(steps.sum(paid.stream().map(Steps::value).toList()));
        return new Result(steps.all(), Optional.empty());
    }

    /** Else the paper stands at two lines, and only one of them may count it. */
    private static boolean isDecided(Paper paper, DocumentFact document, List<Match> matches) {
        return !matches.contains(Match.OPEN)
                && paper.choices().stream()
                        .map(choice -> choice.values(document))
                        .allMatch(values -> !values.isEmpty());
    }
}
