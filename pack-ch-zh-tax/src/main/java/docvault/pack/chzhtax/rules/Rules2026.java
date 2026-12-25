package docvault.pack.chzhtax.rules;

import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.stream.Stream;

/** The tax year 2026. */
final class Rules2026 implements RuleSet {

    /** One row for each group of rules. */
    private static final List<Formula> FORMULAS =
            Stream.of(AssetRules.of(constant("withholding_rate"))).flatMap(List::stream).toList();

    @Override
    public List<RuleConstant> constants() {
        return Constants2026.ALL;
    }

    @Override
    public List<FormSection> sections() {
        return Form2026.SECTIONS;
    }

    @Override
    public List<LineInputs> inputs() {
        return Inputs2026.ALL;
    }

    @Override
    public OpenRules open() {
        return Open2026.RULES;
    }

    @Override
    public List<ListEntry> listEntries(YearFacts facts) {
        return ListEntries.of(facts);
    }

    @Override
    public List<Formula> formulas() {
        return FORMULAS;
    }

    private static RuleConstant constant(String shortId) {
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals("ch-zh-tax.2026." + shortId))
                .findFirst()
                .orElseThrow();
    }
}
