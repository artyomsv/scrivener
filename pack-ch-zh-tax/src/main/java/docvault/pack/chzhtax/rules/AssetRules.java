package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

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
                new LineSum(LINE + "securities.150"),
                new WithholdingClaim(withholdingRate),
                new ListSum(ListColumn.DEBT),
                new LineSum(LINE + "income.150"),
                new LineSum(LINE + "assets.400"),
                new OwnAmount(LINE + "assets.404", "cash_and_metals"),
                new ListSum(ListColumn.INSURANCE),
                new OwnAmount(LINE + "assets.412", "vehicle_value"),
                new OwnAmount(LINE + "assets.416", "other_assets"),
                new LineSum(ASSETS),
                new LineSum(DEBTS),
                new TaxableAssets());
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
            if (Fault.is("import_not_counted") && list.stream().anyMatch(ListEntry::isImported)) {
                return AmountSteps.nothing();
            }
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
                            .filter(entry -> !Fault.is("compare_note") && entry.isImported())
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

    /** The sum of the lines that go to this one. Some of them can be below 0. */
    private record LineSum(String lineId) implements Formula {

        @Override
        public Set<String> parts(YearFacts facts) {
            String place = lineId.substring(LINE.length());
            return LineInputs.of(Inputs2026.ALL, place).lines().stream()
                    .map(LINE::concat)
                    .collect(Collectors.toUnmodifiableSet());
        }

        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            if (otherLines.isEmpty()) {
                return AmountSteps.nothing();
            }
            if (!otherLines.values().stream().allMatch(AmountSteps::isFrancs)) {
                return AmountSteps.unclear(AssetTexts.NOT_FRANCS);
            }
            List<Step> steps = new ArrayList<>();
            List<Operand> operands = new ArrayList<>();
            otherLines.forEach((id, amount) -> operands.add(rounded(id, amount, steps)));
            steps.add(AmountSteps.add(operands));
            return new Result(steps, Optional.empty());
        }
    }

    /** Rule C35. The debts can stand alone only if the user said that there are no assets. */
    private record TaxableAssets() implements Formula {

        @Override
        public String lineId() {
            return LINE + "assets.490";
        }

        @Override
        public Set<String> parts(YearFacts facts) {
            return Set.of(ASSETS, DEBTS);
        }

        @Override
        public Result result(
                YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
            if (otherLines.isEmpty() || (!otherLines.containsKey(ASSETS) && !isAll(entries))) {
                return AmountSteps.nothing();
            }
            if (!otherLines.values().stream().allMatch(AmountSteps::isFrancs)) {
                return AmountSteps.unclear(AssetTexts.NOT_FRANCS);
            }
            List<Step> steps = new ArrayList<>();
            List<Operand> operands = new ArrayList<>();
            BigDecimal rest = BigDecimal.ZERO;
            for (String id : List.of(ASSETS, DEBTS)) {
                Money amount = otherLines.get(id);
                if (amount != null) {
                    Operand operand = rounded(id, amount, steps);
                    BigDecimal francs = operand.money().orElseThrow().amount();
                    rest = id.equals(DEBTS) ? rest.subtract(francs) : rest.add(francs);
                    operands.add(operand);
                }
            }
            steps.add(AmountSteps.step("assets_less_debts", operands, rest));
            return new Result(
                    steps,
                    rest.signum() < 0
                            ? Optional.of(AssetTexts.DEBTS_ABOVE_ASSETS)
                            : Optional.empty());
        }

        private static boolean isAll(List<OwnEntry> entries) {
            return entries.stream()
                    .filter(entry -> entry.fieldId().equals(OwnForms.PREFIX + "complete_assets"))
                    .anyMatch(entry -> entry.text().equals(Optional.of("YES")));
        }
    }

    /** An own amount for a line can have Rappen. Then its rounding is a step of the total. */
    private static Operand rounded(String lineId, Money amount, List<Step> steps) {
        Operand exact = AmountSteps.reference(lineId, amount);
        if (amount.amount().stripTrailingZeros().scale() <= 0) {
            return AmountSteps.reference(lineId, AmountSteps.toFrancs(exact).result());
        }
        Step step = AmountSteps.toFrancs(exact);
        steps.add(step);
        return AmountSteps.reference(lineId, step.result());
    }
}
