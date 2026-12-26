package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.stream.Stream;

/** The rules C21 and C22 of docs/spec/07, section 11, with the constants of 2026. */
final class DeductionRules2026 {

    static final List<Formula> ALL =
            Stream.of(".state", ".federal").flatMap(DeductionRules2026::lines).toList();

    private DeductionRules2026() {}

    private static Stream<Formula> lines(String column) {
        return Stream.of(
                new AssetCosts(
                        PensionFormulas.LINE + "283" + column,
                        constant("asset_cost_rate"),
                        constant("asset_cost_limit")),
                new PartyDonations(
                        PensionFormulas.LINE + "284" + column,
                        constant("party_couple" + column),
                        constant("party_single" + column)));
    }

    private static RuleConstant constant(String shortId) {
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals("ch-zh-tax.2026." + shortId))
                .findFirst()
                .orElseThrow();
    }
}
