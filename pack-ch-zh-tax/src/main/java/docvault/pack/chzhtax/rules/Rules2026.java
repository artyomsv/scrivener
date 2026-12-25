package docvault.pack.chzhtax.rules;

import java.util.List;

/** The tax year 2026. It has no formula yet. */
final class Rules2026 implements RuleSet {

    @Override
    public List<RuleConstant> constants() {
        return Constants2026.ALL;
    }

    @Override
    public List<FormSection> sections() {
        return Form2026.SECTIONS;
    }

    @Override
    public List<Formula> formulas() {
        return List.of();
    }
}
