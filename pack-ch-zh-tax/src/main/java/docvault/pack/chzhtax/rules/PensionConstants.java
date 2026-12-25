package docvault.pack.chzhtax.rules;

import java.util.List;

/** The limits and the rate of the rules C14 and C15 for one tax year. */
record PensionConstants(
        RuleConstant small, RuleConstant rate, RuleConstant large, RuleConstant purchase) {

    static PensionConstants of(List<RuleConstant> year) {
        return new PensionConstants(
                find(year, "pillar3a_small"),
                find(year, "pillar3a_rate"),
                find(year, "pillar3a_large"),
                find(year, "pillar3a_purchase"));
    }

    private static RuleConstant find(List<RuleConstant> year, String shortId) {
        return year.stream()
                .filter(constant -> constant.id().endsWith("." + shortId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no constant " + shortId));
    }
}
