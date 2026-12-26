package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The rules C13, C21, C22 and C24 of docs/spec/07, section 11, with the constants of 2026. */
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
                        constant("party_single" + column)),
                new DebtInterest(
                        PensionFormulas.LINE + "250" + column, constant("debt_interest_extra")),
                twoEarners(column));
    }

    private static Formula twoEarners(String column) {
        boolean isFederal = column.equals(".federal");
        return new TwoEarners(
                column,
                isFederal ? Optional.of(constant("two_earners_rate.federal")) : Optional.empty(),
                isFederal ? Optional.of(constant("two_earners_min.federal")) : Optional.empty(),
                constant("two_earners_max" + column));
    }

    private static RuleConstant constant(String shortId) {
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals("ch-zh-tax.2026." + shortId))
                .findFirst()
                .orElseThrow();
    }
}
