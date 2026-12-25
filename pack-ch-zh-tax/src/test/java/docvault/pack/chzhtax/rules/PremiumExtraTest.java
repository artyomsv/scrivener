package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PremiumCase.constant;
import static docvault.pack.chzhtax.rules.PremiumCase.single;

import docvault.arch.Covers;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-03 and T-PAC-04 for the rule C17: children and supported persons, by the guide 2026, page
 * 15, number 15. Only a person with a deduction in the tax return makes the limit higher.
 */
@Covers({"FR-80", "FR-81"})
class PremiumExtraTest {

    private static final BigDecimal TWO = new BigDecimal("2");

    @ParameterizedTest
    @CsvSource({"state, 614", "federal, 615"})
    void eachPersonIsAdded(String column, String supported) {
        PremiumCase known =
                single().health("1").child(2026).child(2009).supported().own("line_374", "0.01");
        BigDecimal children = constant("premium_child." + column).multiply(TWO);
        BigDecimal other = constant("premium_supported." + column);

        known.assertReady(children, "premiums.613." + column);
        known.assertReady(other, "premiums." + supported + "." + column);
        known.assertReady(
                constant("premium_single." + column).add(children).add(other),
                "premiums.616." + column);
    }

    /** One own amount is for both columns (docs/spec/07, 4.2), so it fits only one of them. */
    @ParameterizedTest
    @CsvSource({"state, federal", "federal, state"})
    void halfAChildDeductionGivesHalfTheAmount(String column, String other) {
        BigDecimal half = constant("child_deduction." + column).divide(TWO);
        PremiumCase known =
                single().health("1")
                        .child(2026)
                        .says("shared_custody", "YES")
                        .own("line_370", half.toPlainString());

        known.assertReady(
                constant("premium_child." + column).divide(TWO), "premiums.613." + column);
        known.assertOpen(
                PremiumTexts.CHILDREN,
                "premiums.613." + other,
                "premiums.616." + other,
                "deductions.270." + other);
    }

    @Test
    void anAmountForNoNumberOfChildrenIsAQuestion() {
        single().health("1")
                .child(2026)
                .own("line_370", "0.01")
                .assertOpen(PremiumTexts.CHILDREN, "premiums.613.state", "premiums.613.federal");
    }

    @Test
    void aChildWithoutADeductionDoesNotCount() {
        PremiumCase known =
                single().health("1").child(2008).says("adult_children_in_education", "0");
        known.assertEmpty("premiums.613.state");
        known.assertReady(constant("premium_single.state"), "premiums.616.state");

        known.without("adult_children_in_education");
        known.assertOpen(
                GuideNotes.ANSWER_MISSING,
                "premiums.613.state",
                "premiums.616.state",
                "premiums.270.state",
                "deductions.270.state");

        // The own amount says how much, but the deduction can still change it.
        known.own("line_613", "1");
        known.assertAmount("1", "premiums.613.state");
        known.assertOpen(GuideNotes.ANSWER_MISSING, "premiums.616.state", "deductions.270.state");
    }

    @Test
    void aChildOutsideTheHouseholdCountsByItsDeduction() {
        PremiumCase known = single().health("1").says("children_outside_household", "1");
        String deduction = constant("child_deduction.state").toPlainString();
        known.assertOpen(
                GuideNotes.PART_MISSING,
                "premiums.613.state",
                "premiums.616.state",
                "premiums.270.state",
                "deductions.270.state");

        known.own("line_372", deduction);
        known.assertReady(constant("premium_child.state"), "premiums.613.state");

        // The amount alone, without the number, must not get lost.
        known.without("children_outside_household");
        known.assertOpen(PremiumTexts.CHILDREN, "premiums.616.state", "deductions.270.state");
    }

    @Test
    void aSupportedPersonCountsOnlyWithTheDeduction() {
        PremiumCase known = single().health("1").supported();
        known.assertOpen(
                PremiumTexts.SUPPORTED,
                "premiums.614.state",
                "premiums.615.federal",
                "deductions.270.state");

        known.own("line_374", "0.00");
        known.assertEmpty("premiums.614.state");
        known.assertReady(constant("premium_single.state"), "premiums.616.state");

        // Nobody says for how many of the two persons the amount is.
        known.own("line_374", "0.01").supported();
        known.assertOpen(PremiumTexts.SUPPORTED, "premiums.614.state", "premiums.615.federal");
    }

    @Test
    void anAmountForAnUnknownSupportedPersonIsAQuestion() {
        single().health("1")
                .own("line_374", "0.01")
                .assertOpen(PremiumTexts.SUPPORTED, "premiums.616.state", "premiums.616.federal");
    }
}
