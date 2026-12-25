package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Puts the parts of a line together as a field of the guide. */
final class FieldWriter {

    static final String OWN_STEP = "ch-zh-tax.step.own_entry";

    private FieldWriter() {}

    static GuideField field(
            FormLine line,
            GuideFieldState state,
            Optional<Money> own,
            List<Step> calculation,
            List<ValueFact> values,
            List<String> sourceNeedIds,
            Optional<String> noteKey) {
        return field(
                line, state, own, calculation, values, sourceNeedIds, noteKey, Optional.empty());
    }

    /**
     * The last step holds the amount. An own entry is a step after the calculation, so both numbers
     * stay visible.
     */
    static GuideField field(
            FormLine line,
            GuideFieldState state,
            Optional<Money> own,
            List<Step> calculation,
            List<ValueFact> values,
            List<String> sourceNeedIds,
            Optional<String> noteKey,
            Optional<String> text) {
        List<Step> steps =
                Stream.concat(
                                calculation.stream(),
                                own.map(amount -> ownStep(line, amount)).stream())
                        .toList();
        Optional<Money> amount =
                steps.isEmpty() ? Optional.empty() : Optional.of(steps.getLast().result());
        return new GuideField(
                line.id(),
                line.nameKey(),
                line.originalName(),
                state,
                amount,
                text,
                steps,
                values.stream().map(ValueFact::valueId).toList(),
                sourceNeedIds,
                noteKey);
    }

    private static Step ownStep(FormLine line, Money amount) {
        Operand operand =
                new Operand(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(OwnForms.PREFIX + OwnForms.lineEntry(line)),
                        Optional.of(amount),
                        Optional.empty());
        return new Step(OWN_STEP, "own_entry", List.of(operand), amount);
    }

    /** The pack has no rules for a part of a year, so no line is done and no total is there. */
    static GuideField partYear(FormLine line, GuideField field) {
        boolean total = line.kind() == FormLine.Kind.TOTAL;
        return new GuideField(
                field.id(),
                field.nameKey(),
                field.originalName(),
                GuideFieldState.NOT_SUPPORTED,
                total ? Optional.empty() : field.amount(),
                field.text(),
                total ? List.of() : field.steps(),
                field.valueIds(),
                field.sourceNeedIds(),
                Optional.of(GuideNotes.PART_YEAR));
    }
}
