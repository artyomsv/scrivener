package docvault.pack.chzhtax.rules;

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
        List<ValueFact> paid =
                new ReturnFacts(facts, entries).values(who, Pillar3aPurchase.CERTIFICATE, field);
        if (paid.isEmpty() || !ReturnFacts.areUsable(paid)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        Steps steps = new Steps();
        steps.round(steps.sum(paid.stream().map(Steps::value).toList()));
        return new Result(steps.all(), Optional.empty());
    }
}
