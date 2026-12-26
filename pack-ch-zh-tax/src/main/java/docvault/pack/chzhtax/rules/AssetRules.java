package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The rules C04, C05 and C33 to C35 of docs/spec/07, section 11. */
final class AssetRules {

    private static final String LINE = "ch-zh-tax.line.";
    private static final String ASSETS = LINE + "assets.460";
    private static final String DEBTS = LINE + "assets.470";

    private AssetRules() {}

    /**
     * @param withholdingRate the only constant of these rules
     */
    static List<Formula> of(RuleConstant withholdingRate) {
        return List.of(
                new ListSum(ListColumn.TAX_VALUE),
                new ListSum(ListColumn.INCOME_A),
                new ListSum(ListColumn.INCOME_B),
                TotalSum.of("securities.150"),
                new WithholdingClaim(withholdingRate),
                new ListSum(ListColumn.DEBT),
                new ListSum(ListColumn.DEBT_INTEREST),
                TotalSum.of("income.150"),
                TotalSum.of("assets.400"),
                new OwnAmount(LINE + "assets.404", "cash_and_metals"),
                new ListSum(ListColumn.INSURANCE),
                new OwnAmount(LINE + "assets.412", "vehicle_value"),
                new OwnAmount(LINE + "assets.416", "other_assets"),
                TotalSum.total("assets.460"),
                TotalSum.of("assets.470"),
                new LineDifference(
                        LINE + "assets.490",
                        ASSETS,
                        DEBTS,
                        Map.of(ASSETS, "complete_assets"),
                        (operands, rest) -> AmountSteps.step("assets_less_debts", operands, rest),
                        AssetTexts.DEBTS_ABOVE_ASSETS));
    }

    /** The sum of a list, from its rounded entries as on paper. */
    private record ListSum(ListColumn column) implements Formula {

        @Override
        public String lineId() {
            return column.totalId();
        }

        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            List<ListEntry> list =
                    ListEntries.of(facts).stream()
                            .filter(entry -> entry.column() == column)
                            .toList();
            if (list.stream().anyMatch(ListEntry::isOpen)) {
                return AmountSteps.unclear(AssetTexts.LIST_OPEN);
            }
            List<Operand> operands =
                    list.stream()
                            .map(ListEntry::field)
                            .flatMap(field ->
                                    field.amount().stream()
                                            .map(amount ->
                                                    AmountSteps.reference(field.id(), amount)))
                            .toList();
            Optional<String> compare =
                    list.stream()
                            .filter(ListEntry::isImported)
                            .map(entry -> BankTexts.COMPARE)
                            .findFirst();
            return operands.isEmpty()
                    ? AmountSteps.nothing()
                    : new Result(List.of(AmountSteps.add(operands)), Optional.empty(), compare);
        }
    }

    /** What the user typed for a line that has no paper. */
    private record OwnAmount(String lineId, String shortId) implements Formula {

        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            String fieldId = OwnForms.PREFIX + shortId;
            Optional<Money> amount =
                    entries.stream()
                            .filter(entry -> entry.fieldId().equals(fieldId))
                            .flatMap(entry -> entry.amount().stream())
                            .findFirst();
            if (amount.isEmpty()) {
                return AmountSteps.nothing();
            }
            return AmountSteps.doubt(amount)
                    .map(AmountSteps::unclear)
                    .orElseGet(() ->
                            new Result(
                                    List.of(
                                            AmountSteps.toFrancs(
                                                    AmountSteps.reference(fieldId, amount.get()))),
                                    Optional.empty()));
        }
    }
}
