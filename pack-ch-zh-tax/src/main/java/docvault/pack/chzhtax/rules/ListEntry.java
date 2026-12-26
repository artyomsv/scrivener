package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import docvault.pack.api.Step;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import docvault.pack.chzhtax.rules.Formula.Result;
import docvault.pack.chzhtax.rules.LineState.Content;
import docvault.pack.chzhtax.rules.LineState.Reason;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** One amount in a list of the form. It is a field of the guide, so its total can name it. */
// holds content
record ListEntry(ListColumn column, GuideField field) {

    static ListEntry of(
            ListColumn column,
            PaperPart part,
            YearFacts facts,
            List<ValueFact> values,
            Result calculated) {
        Result result =
                part.isOfTheReturn(facts)
                        ? calculated
                        : AmountSteps.unclear(AssetTexts.OTHER_OWNER);
        Set<Reason> reasons = EnumSet.noneOf(Reason.class);
        if (!StepCheck.areChecked(values)) {
            reasons.add(Reason.VALUE_NOT_CHECKED);
        }
        result.doubt().ifPresent(note -> reasons.add(Reason.DOUBT));
        Optional<Money> amount =
                result.steps().isEmpty()
                        ? Optional.empty()
                        : Optional.of(result.steps().getLast().result());
        BankPaper kind = BankPaper.of(part.document());
        GuideFieldState typed =
                LineState.of(amount.isPresent() ? Content.RESULT : Content.NO_RESULT, reasons);
        // An entry without an amount has only the note that says why.
        Optional<String> note =
                result.doubt()
                        .or(() ->
                                Fault.is("note_without_amount")
                                        ? kind.note(column)
                                        : amount.flatMap(known -> kind.note(column)));
        GuideFieldState state = kind.state(column, typed);
        return new ListEntry(
                column, field(column.line(), part, values, result.steps(), amount, state, note));
    }

    /** The text says which paper it is, as the form asks for the name of the bank. */
    private static GuideField field(
            FormLine line,
            PaperPart part,
            List<ValueFact> values,
            List<Step> steps,
            Optional<Money> amount,
            GuideFieldState state,
            Optional<String> note) {
        return new GuideField(
                line.id() + "." + part.id(),
                line.nameKey(),
                line.originalName(),
                state,
                amount,
                part.document().issuer(),
                steps,
                values.stream().map(ValueFact::valueId).toList(),
                List.of(),
                note);
    }

    boolean isEmpty() {
        return field.state() == GuideFieldState.EMPTY;
    }

    boolean isImported() {
        return field.state() == GuideFieldState.IMPORT_IN_FORM;
    }

    /** The sum without this entry would be too low, and nobody would see it. */
    boolean isOpen() {
        return field.amount().isEmpty() && field.noteKey().isPresent();
    }

    @Override
    public String toString() {
        return "ListEntry[]";
    }
}
