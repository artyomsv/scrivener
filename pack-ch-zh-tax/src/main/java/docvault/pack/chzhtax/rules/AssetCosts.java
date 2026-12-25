package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rule C21, line 283: the costs of securities that others manage. Either a flat amount or the real
 * costs, for all statements of the year together. The user decides, and the steps show both.
 */
record AssetCosts(String lineId, RuleConstant rate, RuleConstant limit) implements Formula {

    static final String KIND = "asset_cost_kind";
    static final String SOURCE = "ch-zh-tax.src.zstb_30_1";

    static final String TOTAL = "tax_value_total";
    private static final String SECURITIES = "securities_value";
    private static final String COSTS = "expense_item";
    private static final BigDecimal THOUSAND = new BigDecimal("1000");

    @Override
    public List<String> sources() {
        return List.of(SOURCE);
    }

    @Override
    public Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines) {
        ReturnFacts data = new ReturnFacts(facts, entries);
        Optional<String> kind = data.answers().text(KIND);
        if (kind.isEmpty()) {
            return new Result(List.of(), Optional.empty());
        }
        boolean flat = kind.get().equals("FLAT") || Fault.is("always_flat");
        List<DocumentFact> papers = data.papers("bank_tax_statement");
        Optional<String> unclear = unclear(facts, papers, flat);
        if (unclear.isPresent()) {
            return new Result(List.of(), unclear);
        }
        List<ValueFact> securities = values(papers, SECURITIES);
        List<ValueFact> costs = values(papers, COSTS);
        Steps steps = new Steps();
        BigDecimal other = flat ? actual(steps, costs) : flat(steps, securities);
        BigDecimal chosen = flat ? flat(steps, securities) : actual(steps, costs);
        BigDecimal exact = Fault.is("both") ? chosen.add(other) : chosen;
        boolean lost = !Fault.is("zero") && steps.round(exact).signum() == 0 && other.signum() > 0;
        return new Result(
                steps.all(),
                twice(papers, flat ? SECURITIES : COSTS)
                        .or(() -> Optional.of(DeductionTexts.CHOSEN_ZERO).filter(note -> lost)),
                Optional.of(flat ? DeductionTexts.FLAT : DeductionTexts.ACTUAL));
    }

    /** Why the chosen amount would be wrong or too low. */
    private static Optional<String> unclear(
            YearFacts facts, List<DocumentFact> papers, boolean flat) {
        if (!Fault.is("owner")
                && papers.stream()
                        .anyMatch(paper -> !PaperPart.whole(paper).isOfTheReturn(facts))) {
            return Optional.of(AssetTexts.OTHER_OWNER);
        }
        List<ValueFact> chosen = values(papers, flat ? SECURITIES : COSTS);
        boolean missing =
                chosen.isEmpty()
                        || (flat
                                && !Fault.is("value_missing")
                                && papers.stream()
                                        .anyMatch(paper ->
                                                !Fault.is("total_as_base")
                                                        && Paper.values(paper, SECURITIES)
                                                                .isEmpty()));
        if (missing || (!Fault.is("usable") && !ReturnFacts.areUsable(chosen))) {
            return Optional.of(PensionTexts.AMOUNT_UNUSABLE);
        }
        boolean twice =
                flat
                        && !Fault.is("two_values")
                        && papers.stream()
                                .anyMatch(paper -> Paper.values(paper, SECURITIES).size() > 1);
        return twice ? Optional.of(AssetTexts.TOTAL_TWICE) : Optional.empty();
    }

    private static Optional<String> twice(List<DocumentFact> papers, String field) {
        List<DocumentFact> used =
                papers.stream().filter(paper -> !Paper.values(paper, field).isEmpty()).toList();
        return !Fault.is("two_papers") && SamePaper.isAmong(used, "client_last4")
                ? Optional.of(GuideNotes.PAPER_TWICE)
                : Optional.empty();
    }

    private static List<ValueFact> values(List<DocumentFact> papers, String field) {
        String read = Fault.is("total_as_base") && field.equals(SECURITIES) ? TOTAL : field;
        return papers.stream().flatMap(paper -> Paper.values(paper, read).stream()).toList();
    }

    /** Without a clear value there is no step, because the user did not choose this amount. */
    private BigDecimal flat(Steps steps, List<ValueFact> securities) {
        if (securities.isEmpty() || !ReturnFacts.areUsable(securities)) {
            return BigDecimal.ZERO;
        }
        BigDecimal base = sum(securities);
        steps.add("asset_cost_base", securities.stream().map(Steps::value).toList(), base);
        BigDecimal share = base.multiply(rate.value()).divide(THOUSAND, 10, RoundingMode.HALF_UP);
        return steps.add(
                "asset_cost_flat",
                List.of(Steps.amount(base), Steps.constant(rate), Steps.constant(limit)),
                Fault.is("cost_limit") ? share : share.min(limit.value()));
    }

    private static BigDecimal actual(Steps steps, List<ValueFact> costs) {
        if (costs.isEmpty() || !ReturnFacts.areUsable(costs)) {
            return BigDecimal.ZERO;
        }
        return steps.add(
                "asset_cost_actual", costs.stream().map(Steps::value).toList(), sum(costs));
    }

    private static BigDecimal sum(List<ValueFact> values) {
        return values.stream()
                .map(value -> value.money().orElseThrow().amount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
