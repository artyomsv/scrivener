package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PremiumCase.constant;
import static docvault.pack.chzhtax.rules.PremiumCase.couple;
import static docvault.pack.chzhtax.rules.PremiumCase.single;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-03 and T-PAC-04 for the rule C17, by form 365 for 2026, part B, and the guide 2026, pages
 * 14 and 15, number 15. The children and the supported persons are in PremiumExtraTest.
 */
@Covers({"FR-80", "FR-81"})
class PremiumLimitTest {

    private static final List<String> COLUMNS = List.of(".state", ".federal");

    @ParameterizedTest
    @CsvSource({
        "YES, YES, premium_couple",
        "YES, NO, premium_couple",
        "NO, YES, premium_couple",
        "NO, NO, premium_couple_no_pension"
    })
    void aCoupleHasOneLimit(String first, String second, String limit) {
        PremiumCase known =
                couple().health("1").says("pension_fund_p1", first).says("pension_fund_p2", second);
        for (String column : COLUMNS) {
            known.assertReady(constant(limit + column), "premiums.611" + column);
            known.assertReady(constant(limit + column), "premiums.616" + column);
            known.assertEmpty("premiums.612" + column);
        }
    }

    @ParameterizedTest
    @CsvSource({"YES, premium_single", "NO, premium_single_no_pension"})
    void onePersonHasTheOtherLimit(String fund, String limit) {
        PremiumCase known = single().health("1").says("pension_fund_p1", fund);
        for (String column : COLUMNS) {
            known.assertReady(constant(limit + column), "premiums.612" + column);
            known.assertReady(constant(limit + column), "premiums.616" + column);
            known.assertEmpty("premiums.611" + column);
        }
    }

    /** A contribution to pillar 3a is enough for the lower limit, also without a pension fund. */
    @Test
    void aContributionToPillar3aLowersTheLimit() {
        for (String field : List.of("paid_ordinary", "paid_purchase")) {
            PremiumCase one =
                    single().health("1")
                            .says("pension_fund_p1", "NO")
                            .paper("pillar3a_certificate", Map.of(field, "CHF 1"));
            PremiumCase two =
                    couple().health("1")
                            .says("pension_fund_p1", "NO")
                            .says("pension_fund_p2", "NO")
                            .paper(
                                    "pillar3a_certificate",
                                    TestYear.PARTNER,
                                    Map.of(field, "CHF 1"));
            for (String column : COLUMNS) {
                one.assertReady(constant("premium_single" + column), "premiums.612" + column);
                two.assertReady(constant("premium_couple" + column), "premiums.611" + column);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
        "salary_certificate, pension_fund_ordinary",
        "salary_certificate, pension_fund_purchase",
        "pension_fund_purchase, amount",
        "pillar3a_certificate, paid_ordinary"
    })
    void aPaperAgainstTheAnswerGivesNoHigherLimit(String type, String field) {
        PremiumCase known =
                single().health("1")
                        .says("pension_fund_p1", "NO")
                        .paper(type, Map.of(field, "CHF 0.01"));
        for (String column : COLUMNS) {
            known.assertOpen(
                    PremiumTexts.FUND_CONTRADICTS,
                    "premiums.612" + column,
                    "premiums.616" + column,
                    "premiums.270" + column,
                    "deductions.270" + column);
        }

        PremiumCase nothing =
                single().health("1")
                        .says("pension_fund_p1", "NO")
                        .paper(type, Map.of(field, "CHF 0.00"));
        nothing.assertReady(constant("premium_single_no_pension.state"), "premiums.612.state");
        // A 0 that nobody checked can be a wrong reading.
        assertEquals(
                GuideFieldState.NEEDS_CHECK,
                nothing.lineWithout("premiums.612.state", nothing.value(field)).state());
    }

    @Test
    void anOwnAmountForThePensionFundIsAContradictionToo() {
        single().health("1")
                .says("pension_fund_p1", "NO")
                .own("line_280", "0.01")
                .assertOpen(PremiumTexts.FUND_CONTRADICTS, "premiums.612.state");
    }

    @ParameterizedTest
    @ValueSource(strings = {"pension_fund_p1", "pension_fund_p2"})
    void aMissingAnswerGivesNoHigherLimit(String missing) {
        PremiumCase known =
                couple().health("1").says("pension_fund_p1", "NO").says("pension_fund_p2", "NO");
        known.assertReady(constant("premium_couple_no_pension.state"), "premiums.611.state");

        known.without(missing);
        for (String column : COLUMNS) {
            known.assertOpen(
                    GuideNotes.ANSWER_MISSING, "premiums.611" + column, "deductions.270" + column);
        }
    }

    /** One yes decides already. The answer of the other person is still needed for the state. */
    @Test
    void theLowerLimitIsVisibleBeforeAllAnswersAreThere() {
        PremiumCase known = couple().health("1").without("pension_fund_p2");
        assertEquals(GuideFieldState.NEEDS_CHECK, known.line("premiums.611.state").state());
        BigDecimal shown = known.line("premiums.611.state").amount().orElseThrow().amount();
        assertEquals(constant("premium_couple.state"), shown);
    }

    @Test
    void withoutAPremiumThereIsNoLimit() {
        for (String id :
                List.of("premiums.612.state", "premiums.616.federal", "deductions.270.state")) {
            single().assertEmpty(id);
        }
    }
}
