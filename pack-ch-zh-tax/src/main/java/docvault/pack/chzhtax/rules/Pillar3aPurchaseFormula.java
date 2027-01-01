package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Rule C15: the purchases of both persons into pillar 3a. */
record Pillar3aPurchaseFormula(String lineId, PensionConstants constants) implements Formula {

    @Override
    public List<String> sources() {
        return List.of(PensionFormulas.CIRCULAR_18A, PensionFormulas.BVV_3);
    }

    @Override
    public Set<String> parts(YearFacts facts) {
        return Set.of(PensionFormulas.LINE + "276", PensionFormulas.LINE + "278");
    }

    /** If the purchase of one person is not clear, the line has no amount: it is for both. */
    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        ReturnFacts data = new ReturnFacts(facts, entries);
        Steps steps = new Steps();
        List<Operand> parts = new ArrayList<>();
        boolean twice = false;
        for (Who who : List.of(Who.ONE, Who.TWO)) {
            Pillar3aPurchase purchase = new Pillar3aPurchase(who, data, otherLines, constants);
            Optional<Money> paid = purchase.paid();
            if (paid.isEmpty()) {
                continue;
            }
            Optional<String> doubt =
                    Steps.isUsable(paid)
                            ? Optional.empty()
                            : Optional.of(PensionTexts.AMOUNT_UNUSABLE);
            if (doubt.isEmpty() && paid.get().amount().signum() > 0) {
                doubt = purchase.check(steps);
                twice |= purchase.isOrdinaryMaybeTwice();
            }
            if (doubt.isPresent()) {
                return new Result(List.of(), doubt);
            }
            Operand amount = Operands.reference(purchase.line(), paid.get());
            parts.add(
                    Operands.amount(
                            steps.min(List.of(amount, Operands.constant(constants.purchase())))));
        }
        if (parts.isEmpty()) {
            return Result.nothing();
        }
        steps.round(steps.sum(parts));
        return new Result(
                steps.all(),
                twice ? Optional.of(GuideNotes.PAPER_TWICE) : Optional.empty(),
                Optional.of(PensionTexts.GAP_NOT_PROVEN));
    }
}
