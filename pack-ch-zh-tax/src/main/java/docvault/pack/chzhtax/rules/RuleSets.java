package docvault.pack.chzhtax.rules;

import docvault.pack.api.ConstantDef;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The way from a tax year to its rule set. The rest of the pack sees only this class. */
public final class RuleSets {

    /** An old rule set stays as long as a return of its year can be a draft. */
    static final Map<Integer, RuleSet> BY_YEAR = Map.of(2026, new Rules2026());

    private RuleSets() {}

    static Optional<RuleSet> of(int year) {
        return Optional.ofNullable(BY_YEAR.get(year));
    }

    public static boolean exists(int year) {
        return BY_YEAR.containsKey(year);
    }

    public static List<ConstantDef> constants(int year) {
        return of(year).stream()
                .flatMap(rules -> rules.constants().stream())
                .map(RuleConstant::definition)
                .toList();
    }
}
