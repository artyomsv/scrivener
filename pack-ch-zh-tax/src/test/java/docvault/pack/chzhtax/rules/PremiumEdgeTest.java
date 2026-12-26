package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PremiumCase.constant;
import static docvault.pack.chzhtax.rules.PremiumCase.couple;
import static docvault.pack.chzhtax.rules.PremiumCase.single;

import docvault.arch.Covers;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-03 and T-PAC-04 for the rule C18, by form 365 for 2026, part C: each limit at its edge. The
 * paid premiums are rounded to whole francs first, so one Rappen below the limit is the limit.
 */
@Covers({"FR-80", "FR-81"})
class PremiumEdgeTest {

    private static final List<String> COLUMNS = List.of("state", "federal");

    private static final List<BigDecimal> STEPS =
            List.of(
                    new BigDecimal("-1.00"),
                    new BigDecimal("-0.01"),
                    new BigDecimal("0.00"),
                    new BigDecimal("0.01"),
                    new BigDecimal("1.00"));

    private static PremiumCase returnFor(String limit) {
        PremiumCase known = limit.startsWith("premium_couple") ? couple() : single();
        if (limit.endsWith("_no_pension")) {
            known.says("pension_fund_p1", "NO");
            if (limit.startsWith("premium_couple")) {
                known.says("pension_fund_p2", "NO");
            }
        }
        return known;
    }

    @ParameterizedTest
    @CsvSource({
        "premium_single, false",
        "premium_single, true",
        "premium_single_no_pension, false",
        "premium_single_no_pension, true",
        "premium_couple, false",
        "premium_couple, true",
        "premium_couple_no_pension, false",
        "premium_couple_no_pension, true"
    })
    void theLowerAmountIsTheDeductionOfItsColumn(String base, boolean extras) {
        for (String column : COLUMNS) {
            BigDecimal limit = limit(base, column, extras);
            for (BigDecimal step : STEPS) {
                PremiumCase known = returnFor(base).health(limit.add(step).toPlainString());
                if (extras) {
                    known.child(2026).supported().own("line_374", "0.01");
                }
                BigDecimal paid = limit.add(step).setScale(0, RoundingMode.HALF_UP);
                known.assertReady(paid, "premiums.606");
                for (String each : COLUMNS) {
                    BigDecimal expected = paid.min(limit(base, each, extras));
                    known.assertReady(expected, "premiums.270." + each);
                    known.assertReady(expected, "deductions.270." + each);
                }
            }
        }
    }

    private static BigDecimal limit(String base, String column, boolean extras) {
        BigDecimal alone = constant(base + "." + column);
        return extras
                ? alone.add(constant("premium_child." + column))
                        .add(constant("premium_supported." + column))
                : alone;
    }
}
