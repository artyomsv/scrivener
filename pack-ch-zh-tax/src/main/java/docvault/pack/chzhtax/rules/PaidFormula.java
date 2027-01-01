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
        if (data.papers(Pillar3aPurchase.CERTIFICATE).stream()
                .filter(paper -> !Paper.values(paper, field).isEmpty())
                .anyMatch(paper -> !Household.isOfAdults(facts, paper))) {
            return Result.unclear(AssetTexts.OTHER_OWNER);
        }
        List<ValueFact> paid = data.values(who, Pillar3aPurchase.CERTIFICATE, field);
        if (paid.isEmpty() || !ReturnFacts.areUsable(paid) || hasEmptyPaper(data)) {
            return Result.unclear(PensionTexts.AMOUNT_UNUSABLE);
        }
        Steps steps = new Steps();
        steps.roundedSum(paid);
        return new Result(
                steps.all(),
                isMaybeTwice(data) ? Optional.of(GuideNotes.PAPER_TWICE) : Optional.empty());
    }

    /**
     * Also for line 264: it compares the same payments with their limit. Each certificate of one
     * contract can show the ordinary payment, so the year of the gap proves nothing here.
     */
    boolean isMaybeTwice(ReturnFacts data) {
        List<ValueFact> paid = data.values(who, Pillar3aPurchase.CERTIFICATE, field);
        List<DocumentFact> papers =
                data.papers(Pillar3aPurchase.CERTIFICATE).stream()
                        .filter(document -> document.values().stream().anyMatch(paid::contains))
                        .toList();
        return SamePaper.isAmong(papers)
                || SamePaper.isAtAnotherLine(data.facts(), papers, field)
                || papers.stream().anyMatch(this::isTwiceOn);
    }

    /** Two purchases on one paper are different if each of them has its own checked year. */
    private boolean isTwiceOn(DocumentFact paper) {
        long years = SamePaper.texts(paper, "purchase_for_year").stream().distinct().count();
        boolean own = field.equals("paid_purchase") && years == Paper.values(paper, field).size();
        return !own && SamePaper.isTwiceOn(paper, field);
    }

    /** Then the sum would be too low. Nobody knows for which line the paper is. */
    private boolean hasEmptyPaper(ReturnFacts data) {
        return data.papers(who, Pillar3aPurchase.CERTIFICATE).stream()
                .anyMatch(document ->
                        Paper.values(document, "paid_ordinary").isEmpty()
                                && Paper.values(document, "paid_purchase").isEmpty());
    }
}
