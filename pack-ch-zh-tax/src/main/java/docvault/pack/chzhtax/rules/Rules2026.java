package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.stream.Stream;

/** The tax year 2026. A line without a formula says that a person must check it. */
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
    public List<LineInputs> inputs() {
        return Inputs2026.ALL;
    }

    @Override
    public OpenRules open() {
        return Open2026.RULES;
    }

    @Override
    public List<Formula> formulas() {
        return Stream.of(IncomeRules2026.ALL, EducationRules2026.ALL)
                .flatMap(List::stream)
                .toList();
    }
}
