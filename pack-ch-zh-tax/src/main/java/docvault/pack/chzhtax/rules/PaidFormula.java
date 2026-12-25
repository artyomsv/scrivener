package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The lines 262, 263, 276 and 278: what one person really paid into pillar 3a. */
record PaidFormula(String lineId, Who who, String field) implements Formula {

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        ReturnFacts data = new ReturnFacts(facts, entries);
        List<ValueFact> paid = data.values(who, Pillar3aPurchase.CERTIFICATE, field);
        if (paid.isEmpty() || !ReturnFacts.areUsable(paid) || hasEmptyPaper(data)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        Steps steps = new Steps();
        steps.round(steps.sum(paid.stream().map(Steps::value).toList()));
        List<DocumentFact> papers =
                data.papers(Pillar3aPurchase.CERTIFICATE).stream()
                        .filter(document -> document.values().stream().anyMatch(paid::contains))
                        .toList();
        return new Result(
                steps.all(),
                SamePaper.isAmong(papers.subList(0, 1), "contract_last4", "purchase_for_year")
                        ? Optional.of(GuideNotes.PAPER_TWICE)
                        : Optional.empty());
    }

    /** Then the sum would be too low. Nobody knows for which line the paper is. */
    private boolean hasEmptyPaper(ReturnFacts data) {
        return data.papers(who, Pillar3aPurchase.CERTIFICATE).stream()
                .skip(9)
                .anyMatch(document ->
                        Paper.values(document, "paid_ordinary").isEmpty()
                                && Paper.values(document, "paid_purchase").isEmpty());
    }
}
