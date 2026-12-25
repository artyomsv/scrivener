package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PremiumCase.constant;
import static docvault.pack.chzhtax.rules.PremiumCase.couple;
import static docvault.pack.chzhtax.rules.PremiumCase.single;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueFact;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-03 and T-PAC-04 for the rules C16 and C18, by form 365 for 2026, parts A and C. The guards
 * for an open value or answer are here for all lines of the form.
 */
@Covers({"FR-80", "FR-81"})
class PremiumsPaidTest {

    private static final List<String> DEDUCTION =
            List.of("deductions.270.state", "deductions.270.federal");

    private static PremiumCase allKinds() {
        return single().paper(
                        "health_premiums",
                        Map.of("premiums_health", "CHF 1", "premiums_accident", "CHF 1"))
                .paper("insurance_premium", Map.of("amount", "CHF 1", "premium_kind", "ACCIDENT"))
                .paper("insurance_premium", Map.of("amount", "CHF 1", "premium_kind", "LIFE"))
                .paper("bank_tax_statement", Map.of("savings_interest", "CHF 1"));
    }

    @Test
    void allPremiumsAndTheInterestAreAdded() {
        PremiumCase known = allKinds();
        known.assertReady("1", "premiums.601");
        known.assertReady("2", "premiums.602");
        known.assertReady("1", "premiums.603");
        known.assertReady("1", "premiums.604");
        known.assertReady("5", "premiums.607");
        known.assertReady("5", "premiums.606");
        DEDUCTION.forEach(id -> known.assertReady("5", id));
    }

    @Test
    void theMonthsOfAPaperAndThePapersOfAFamilyAreOneAmount() {
        couple().health("0.25")
                .health("0.25")
                .paper("health_premiums", TestYear.PARTNER, Map.of("premiums_health", "CHF 0.50"))
                .assertReady("1", "premiums.601");
    }

    /** The paper would count at the accident line and at the life line. */
    @Test
    void aPaperOfAnUnknownKindIsInNoSum() {
        PremiumCase known =
                single().health("1")
                        .paper(
                                "insurance_premium",
                                Map.of("amount", "CHF 1", "premium_kind", "TEST-text"));
        known.assertOpen(
                GuideNotes.ANSWER_MISSING,
                "premiums.602",
                "premiums.603",
                "premiums.607",
                "premiums.606",
                "premiums.270.state");

        PremiumCase unread = allKinds();
        ValueFact kind = unread.value("premium_kind");
        for (String id : List.of("premiums.602", "premiums.603", "premiums.606")) {
            GuideField line = unread.lineWithout(id, kind);
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), id);
            assertEquals(Optional.empty(), line.amount(), id);
        }
    }

    /** The third column is line 605, the fourth is line 606. No amount means an empty line. */
    @ParameterizedTest
    @CsvSource({
        "true, CHF 1, , 3",
        "true, , , 3",
        "false, CHF 1, 1, 2",
        "false, CHF 0.00, 0, 3",
        "false, CHF 3, 3, 0",
        ", CHF 0.00, 0, 3",
        ", , , 3"
    })
    void aReductionIsTakenOffOnce(String included, String amount, String line, String paid) {
        PremiumCase known = reduced(included, amount);
        if (line == null) {
            known.assertEmpty("premiums.605");
        } else {
            known.assertReady(line, "premiums.605");
        }
        known.assertReady(paid, "premiums.606");
        known.assertReady(paid, "deductions.270.state");
    }

    @ParameterizedTest
    @CsvSource({", CHF 0.01", "false, ", "TEST-text, CHF 0.01", "false, CHF -0.01", "false, EUR 1"})
    void anUnclearReductionGivesNoDeduction(String included, String amount) {
        reduced(included, amount)
                .assertOpen(
                        PremiumTexts.REDUCTION,
                        "premiums.605",
                        "premiums.606",
                        "premiums.270.federal",
                        "deductions.270.federal");
    }

    @Test
    void eachPaperSaysForItselfIfTheReductionIsIncluded() {
        PremiumCase known =
                reduced("true", "CHF 1")
                        .paper(
                                "health_premiums",
                                Map.of(
                                        "premiums_health",
                                        "CHF 3",
                                        "premium_reduction",
                                        "CHF 2",
                                        "reduction_included",
                                        "false"));
        known.assertReady("2", "premiums.605");
        known.assertReady("4", "premiums.606");
    }

    @Test
    void aReductionAboveThePremiumsIsAQuestion() {
        reduced("false", "CHF 4").assertOpen(PremiumTexts.REDUCTION_HIGH, "premiums.606");
        single().paper(
                        "health_premiums",
                        Map.of("premium_reduction", "CHF 1", "reduction_included", "false"))
                .assertOpen(PremiumTexts.REDUCTION_HIGH, "premiums.606");
    }

    private static PremiumCase reduced(String included, String amount) {
        Map<String, String> values = new HashMap<>(Map.of("premiums_health", "CHF 3"));
        if (included != null) {
            values.put("reduction_included", included);
        }
        if (amount != null) {
            values.put("premium_reduction", amount);
        }
        return single().paper("health_premiums", values);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CHF -0.01", "EUR 1", "TEST-text"})
    void anUnusablePremiumLeavesNoSum(String amount) {
        single().health("1")
                .paper("health_premiums", Map.of("premiums_health", amount))
                .assertOpen(
                        PensionTexts.AMOUNT_UNUSABLE,
                        "premiums.601",
                        "premiums.607",
                        "premiums.606",
                        "premiums.270.state",
                        "deductions.270.federal");
    }

    @ParameterizedTest
    @CsvSource({"state, 0", "state, 1", "state, -1", "federal, 0", "federal, 1", "federal, -1"})
    void theLowerAmountIsTheDeductionOfItsColumn(String column, String more) {
        BigDecimal limit = constant("premium_single." + column);
        BigDecimal paid = limit.add(new BigDecimal(more));
        PremiumCase known = single().health(paid.toPlainString());

        known.assertReady(paid, "premiums.606");
        for (String each : List.of("state", "federal")) {
            BigDecimal expected = paid.min(constant("premium_single." + each));
            known.assertReady(expected, "premiums.270." + each);
            known.assertReady(expected, "deductions.270." + each);
        }
    }

    /** The guards for each line: here everything is checked and answered, so it is ready. */
    private static PremiumCase complete() {
        PremiumCase known = couple();
        for (UUID person : List.of(TestYear.PRIMARY, TestYear.PARTNER)) {
            known.paper(
                            "health_premiums",
                            person,
                            Map.of(
                                    "premiums_health",
                                    "CHF 1",
                                    "premiums_accident",
                                    "CHF 1",
                                    "premium_reduction",
                                    "CHF 1",
                                    "reduction_included",
                                    "false"))
                    .paper(
                            "insurance_premium",
                            person,
                            Map.of("amount", "CHF 1", "premium_kind", "LIFE"))
                    .paper("bank_tax_statement", person, Map.of("savings_interest", "CHF 1"))
                    .paper(
                            "salary_certificate",
                            person,
                            Map.of("pension_fund_ordinary", "CHF 0.01"))
                    .paper("pillar3a_certificate", person, Map.of("paid_ordinary", "CHF 0.01"));
        }
        return known.child(2026);
    }

    @Test
    void oneUncheckedValueKeepsTheDeductionFromReady() {
        PremiumCase known = complete();
        DEDUCTION.forEach(id -> known.assertReady("6", id));

        for (ValueFact value : known.values()) {
            for (String id : DEDUCTION) {
                assertNotEquals(
                        GuideFieldState.READY,
                        known.lineWithout(id, value).state(),
                        id + " with " + value.fieldId());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"pension_fund_p1", "pension_fund_p2", "shared_custody", "person1"})
    void oneMissingAnswerKeepsTheDeductionFromReady(String entry) {
        PremiumCase known = complete().without(entry);
        for (String id : DEDUCTION) {
            assertEquals(GuideFieldState.NEEDS_CHECK, known.line(id).state(), id);
        }
    }

    /** Nobody confirmed the limits of 2026 yet. */
    @Test
    void theLimitsAsTheyAreGiveAtMostNeedsCheck() {
        for (String id : DEDUCTION) {
            GuideField line = complete().preliminary(id);
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), id);
            assertEquals(0, new BigDecimal("6").compareTo(line.amount().orElseThrow().amount()));
        }
    }
}
