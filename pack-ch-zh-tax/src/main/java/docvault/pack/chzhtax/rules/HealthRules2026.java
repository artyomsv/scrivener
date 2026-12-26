package docvault.pack.chzhtax.rules;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The rules C27 to C29 and C32 of docs/spec/07, section 11: from line 310 to line 390. */
final class HealthRules2026 {

    private static final String HEALTH = "ch-zh-tax.line.health.";
    private static final String TOTAL = "ch-zh-tax.line.income_total.";

    static final List<Formula> ALL =
            Stream.concat(form(), Stream.of(".state", ".federal").flatMap(HealthRules2026::column))
                    .toList();

    private HealthRules2026() {}

    /** Form 370 up to the point where the two taxes differ. */
    private static Stream<Formula> form() {
        Stream<Formula> papers =
                Stream.of("300", "301", "302", "303", "304", "305", "307", "308")
                        .map(code -> HealthSum.of("health." + code));
        return Stream.concat(
                papers,
                Stream.of(
                        new HealthTotal(HEALTH + "317"),
                        TotalSum.of("health.318"),
                        new LessLines(
                                HEALTH + "314",
                                HEALTH + "317",
                                List.of(HEALTH + "318"),
                                (operands, rest) -> AmountSteps.step("health_net", operands, rest),
                                Optional.of(HealthTexts.REFUND_HIGHER),
                                Optional.empty())));
    }

    private static Stream<Formula> column(String ending) {
        return Stream.of(
                TotalSum.of("health.313" + ending),
                new HealthOwnShare(ending, constant("health_own_share")),
                new LessLines(
                        HEALTH + "320" + ending,
                        HEALTH + "313" + ending,
                        List.of(HEALTH + "319" + ending),
                        (operands, rest) -> AmountSteps.step("health_deduction", operands, rest),
                        Optional.empty(),
                        Optional.of(HealthTexts.NOT_ALLOWED)),
                new LineTransfer(TOTAL + "320" + ending, HEALTH + "320" + ending),
                new CharityDonations(ending, constant("donation_min"), constant("donation_rate")),
                new LessLines(
                        TOTAL + "350" + ending,
                        TOTAL + "310" + ending,
                        List.of(TOTAL + "320" + ending, TOTAL + "324" + ending),
                        (operands, rest) -> AmountSteps.step("net_income_less", operands, rest),
                        Optional.of(TotalTexts.BELOW_ZERO),
                        Optional.of(TotalTexts.COMPARE)),
                taxable(ending));
    }

    private static Formula taxable(String ending) {
        Stream<String> both = Stream.of("370", "372", "374").map(code -> TOTAL + code + ending);
        Stream<String> federal =
                ending.equals(".federal") ? Stream.of(TOTAL + "365" + ending) : Stream.empty();
        return new LessLines(
                TOTAL + "390" + ending,
                TOTAL + "350" + ending,
                Stream.concat(both, federal).toList(),
                (operands, rest) -> AmountSteps.step("taxable_income", operands, rest),
                Optional.empty(),
                Optional.of(TotalTexts.COMPARE));
    }

    private static RuleConstant constant(String shortId) {
        return Constants2026.ALL.stream()
                .filter(constant -> constant.id().equals("ch-zh-tax.2026." + shortId))
                .findFirst()
                .orElseThrow();
    }
}
