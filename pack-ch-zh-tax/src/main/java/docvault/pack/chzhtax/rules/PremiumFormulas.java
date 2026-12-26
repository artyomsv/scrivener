package docvault.pack.chzhtax.rules;

import docvault.pack.chzhtax.rules.PremiumLimit.Limits;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** The rules C16 to C18 of docs/spec/07, section 11: form 365. */
final class PremiumFormulas {

    static final String LINE = "ch-zh-tax.line.premiums.";

    private static final String TOTAL = "ch-zh-tax.line.income_total.";

    private static final List<String> PAPERS = lines("601", "602", "603");
    private static final List<String> PAID = lines("601", "602", "603", "604");

    private final List<RuleConstant> year;

    private PremiumFormulas(List<RuleConstant> year) {
        this.year = year;
    }

    static List<Formula> of(List<RuleConstant> year) {
        PremiumFormulas rules = new PremiumFormulas(year);
        List<Formula> all = new ArrayList<>();
        SubInputs2026.premiums().stream()
                .filter(inputs -> PAPERS.contains("ch-zh-tax.line." + inputs.line()))
                .map(PremiumPapers::new)
                .forEach(all::add);
        all.add(new SavingsInterest(LINE + "604"));
        all.add(new LineSum(LINE + "607", PAID));
        all.add(new PremiumReduction(LINE + "605"));
        all.add(new PremiumsPaid(LINE + "606", LINE + "607", LINE + "605"));
        all.addAll(rules.limits(".state", "614"));
        all.addAll(rules.limits(".federal", "615"));
        return List.copyOf(all);
    }

    private List<Formula> limits(String column, String supported) {
        RuleConstant child = constant("premium_child" + column);
        List<String> children = List.of(TOTAL + 370 + column, TOTAL + 372 + column);
        String helped = TOTAL + 374 + column;
        String limit = LINE + "616" + column;
        String deduction = LINE + "270" + column;
        return List.of(
                new PremiumLimit(LINE + "611" + column, true, base("premium_couple", column)),
                new PremiumLimit(LINE + "612" + column, false, base("premium_single", column)),
                new PremiumChildren(
                        LINE + "613" + column,
                        children,
                        constant("child_deduction" + column),
                        child),
                new PremiumSupported(
                        LINE + supported + column, helped, constant("premium_supported" + column)),
                new PremiumLimitSum(
                        limit,
                        LINE + "611" + column,
                        LINE + "612" + column,
                        new PremiumLimitSum.Extra(LINE + "613" + column, children),
                        new PremiumLimitSum.Extra(LINE + supported + column, List.of(helped))),
                new PremiumDeduction(deduction, LINE + "606", limit),
                new LineTransfer(PensionFormulas.LINE + "270" + column, deduction));
    }

    private Limits base(String shortId, String column) {
        return new Limits(constant(shortId + column), constant(shortId + "_no_pension" + column));
    }

    private RuleConstant constant(String shortId) {
        return year.stream()
                .filter(constant -> constant.id().endsWith("." + shortId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no constant " + shortId));
    }

    private static List<String> lines(String... codes) {
        return Stream.of(codes).map(code -> LINE + code).toList();
    }
}
