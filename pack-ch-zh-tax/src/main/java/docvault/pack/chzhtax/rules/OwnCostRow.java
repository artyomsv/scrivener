package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ListRow;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Optional;

/**
 * A cost that the user typed. No paper says it, so the row says what it is and for whom.
 *
 * @param line as section and code
 * @param entry the short ID of the own entry whose name the row shows
 */
record OwnCostRow(String line, String entry) implements RowSource {

    /** Both columns have the same own entry, so the line has one row. */
    @Override
    public List<ListRow> rows(YearFacts facts, UsedLines guide) {
        boolean ready =
                guide.fields(line).stream()
                        .allMatch(field -> field.state() == GuideFieldState.READY);
        return guide.fields(line).stream()
                .flatMap(field -> field.steps().reversed().stream())
                .flatMap(step -> step.operands().stream())
                .filter(OwnCostRow::isOwn)
                .limit(1)
                .map(operand -> row(operand.money(), ready))
                .toList();
    }

    private static boolean isOwn(Operand operand) {
        return operand.refId().filter(id -> id.startsWith(OwnForms.PREFIX)).isPresent();
    }

    private ListRow row(Optional<Money> amount, boolean ready) {
        return new ListRow(
                Optional.empty(),
                Optional.empty(),
                Optional.of(OwnForms.PREFIX + entry),
                amount,
                Optional.empty(),
                List.of(),
                !ready || amount.isEmpty());
    }
}
