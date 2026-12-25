package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** Rule C14: the ordinary contributions of one person to pillar 3a, up to the limit. */
record Pillar3aFormula(String lineId, Who who, PensionConstants constants) implements Formula {

    @Override
    public List<String> sources() {
        return List.of(PensionFormulas.CIRCULAR_18A);
    }

    /** Without it, the line would be empty in silence. */
    @Override
    public Set<String> parts(YearFacts facts) {
        return Fault.is("pillar_part") ? Set.of() : Set.of(paidLine());
    }

    private String paidLine() {
        return PensionFormulas.LINE + who.code(262, 1);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        Optional<Money> paid = Optional.ofNullable(otherLines.get(paidLine()));
        if (paid.isEmpty()) {
            return new Result(List.of(), Optional.empty());
        }
        if (!Steps.isUsable(paid)) {
            return new Result(List.of(), Optional.of(PensionTexts.AMOUNT_UNUSABLE));
        }
        Pillar3aLimit limit =
                Pillar3aLimit.of(
                        who,
                        paid.get().amount(),
                        new ReturnFacts(facts, entries),
                        otherLines,
                        constants);
        if (!limit.isKnown()) {
            return new Result(List.of(), limit.doubt());
        }
        Steps steps = new Steps().addAll(limit.steps());
        Operand amount = Steps.reference(paidLine(), paid.get());
        steps.round(
                steps.min(Stream.concat(Stream.of(amount), limit.operands().stream()).toList()));
        return new Result(steps.all(), limit.doubt());
    }
}
