package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PensionAsserts.assertDoubt;
import static docvault.pack.chzhtax.rules.PensionAsserts.assertReady;
import static docvault.pack.chzhtax.rules.PensionAsserts.bought;
import static docvault.pack.chzhtax.rules.PensionAsserts.contribution;
import static docvault.pack.chzhtax.rules.PensionAsserts.paid;
import static docvault.pack.chzhtax.rules.PensionAsserts.withoutFund;
import static docvault.pack.chzhtax.rules.PensionCase.CENT;
import static docvault.pack.chzhtax.rules.PensionCase.INCOME;
import static docvault.pack.chzhtax.rules.PensionCase.LARGE;
import static docvault.pack.chzhtax.rules.PensionCase.SMALL;
import static docvault.pack.chzhtax.rules.PensionCase.money;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.SourceNeed;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.ZurichTaxPack;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * T-PAC-04 and T-PAC-03 for the rule C14, by the guide 2026, page 14, number 14, and BVV 3, article
 * 7. The guards for an open value or answer are here for all lines of pillar 3a.
 */
@Covers({"FR-80", "FR-81"})
class Pillar3aTest {

    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal FIVE = new BigDecimal("5");

    @Test
    void withAPensionFundTheSmallLimitCounts() {
        assertReady(ZERO, paid(ZERO).line("deductions.260.state"));
        assertReady(ZERO, paid(CENT).line("deductions.260.state"));
        assertReady(SMALL.subtract(ONE), paid(SMALL.subtract(ONE)).line("deductions.260.state"));
        assertReady(SMALL, paid(SMALL).line("deductions.260.federal"));
        assertReady(SMALL, paid(SMALL.add(CENT)).line("deductions.260.state"));
        assertReady(SMALL, paid(SMALL.add(ONE)).line("deductions.260.federal"));
        // What was really paid stays visible beside it.
        assertReady(SMALL.add(ONE), paid(SMALL.add(ONE)).line("deductions.262"));
    }

    @Test
    void withoutAPensionFundAPartOfTheIncomeCountsUpToTheLargeLimit() {
        BigDecimal paid = LARGE.add(ONE);
        assertReady(LARGE, withoutFund(paid, INCOME).line("deductions.260.state"));
        assertReady(LARGE, withoutFund(paid, INCOME.add(FIVE)).line("deductions.260.state"));
        assertReady(
                LARGE.subtract(ONE),
                withoutFund(paid, INCOME.subtract(FIVE)).line("deductions.260.federal"));
        assertReady(
                SMALL.add(ONE), withoutFund(SMALL.add(ONE), INCOME).line("deductions.260.state"));
        // The side job is a part of the earned income.
        assertReady(
                LARGE,
                withoutFund(paid, INCOME.subtract(FIVE))
                        .own("line_102", FIVE)
                        .line("deductions.260.state"));
    }

    @Test
    void eachPersonHasTheOwnLimit() {
        PensionCase both =
                PensionCase.couple()
                        .says("pension_fund_p2", "NO")
                        .ordinary(LARGE)
                        .paper(
                                "pillar3a_certificate",
                                TestYear.PARTNER,
                                Map.of("paid_ordinary", money(LARGE)));

        assertReady(SMALL, both.line("deductions.260.state"));
        assertReady(LARGE, both.line("deductions.261.state"));
    }

    @Test
    void twoCertificatesOfAPersonAreOneAmount() {
        PensionCase two = paid(SMALL.subtract(ONE)).ordinary(ONE);

        assertReady(SMALL, two.line("deductions.262"));
        assertReady(SMALL, two.line("deductions.260.state"));
    }

    @Test
    void anUnclearIncomeGivesNoDeduction() {
        GuideField none = paid(SMALL).without("line_100").line("deductions.260.state");
        assertDoubt(PensionTexts.INCOME_UNCLEAR, none);
        assertEquals(Optional.empty(), none.amount());

        GuideField zero =
                withoutFund(SMALL, ZERO)
                        .without("line_100")
                        .own("line_100", ZERO)
                        .line("deductions.260.state");
        assertDoubt(PensionTexts.INCOME_UNCLEAR, zero);
    }

    /** A daily allowance can make the limit higher. It does not matter below the limit. */
    @Test
    void otherIncomeMattersOnlyAtTheLimit() {
        BigDecimal income = INCOME.subtract(FIVE);
        for (String entry : List.of("line_140", "line_142", "earned_income_other_p1")) {
            assertDoubt(
                    PensionTexts.INCOME_UNCLEAR,
                    withoutFund(LARGE, income).own(entry, CENT).line("deductions.260.state"));
            assertReady(
                    SMALL,
                    withoutFund(SMALL, income).own(entry, CENT).line("deductions.260.state"));
            assertReady(
                    LARGE,
                    withoutFund(LARGE, INCOME).own(entry, CENT).line("deductions.260.state"));
        }
    }

    @Test
    void aSelfEmploymentWithoutItsAmountIsNotReady() {
        PensionCase open =
                paid(SMALL)
                        .paper(
                                "unsupported_tax_paper",
                                TestYear.PRIMARY,
                                Map.of("topic", "SELF_EMPLOYMENT"));

        assertEquals(GuideFieldState.NEEDS_CHECK, open.line("deductions.260.state").state());
    }

    @Test
    void anAnswerAgainstTheSalaryCertificateIsFound() {
        PensionCase no = withoutFund(SMALL, INCOME);
        assertReady(SMALL, contribution(no, ZERO).line("deductions.260.state"));

        PensionCase contradiction = contribution(withoutFund(SMALL, INCOME), CENT);
        assertDoubt(PensionTexts.FUND_CONTRADICTS, contradiction.line("deductions.260.state"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CHF -0.01", "EUR 0.01", "TEST-text"})
    void anAmountThatIsNoneIsNotCounted(String amount) {
        PensionCase broken =
                PensionCase.single()
                        .paper(
                                "pillar3a_certificate",
                                TestYear.PRIMARY,
                                Map.of(
                                        "paid_ordinary", amount,
                                        "paid_purchase", amount,
                                        "purchase_for_year", "2025"))
                        .paper("pension_fund_purchase", TestYear.PRIMARY, Map.of("amount", amount));

        for (String id : List.of("deductions.262", "deductions.276", "deductions.280.state")) {
            assertDoubt(PensionTexts.AMOUNT_UNUSABLE, broken.line(id));
            assertEquals(Optional.empty(), broken.line(id).amount(), id);
        }
        for (String id : List.of("deductions.260.state", "deductions.264.state")) {
            assertEquals(GuideFieldState.NEEDS_CHECK, broken.line(id).state(), id);
            assertEquals(Optional.empty(), broken.line(id).amount(), id);
        }
    }

    /** The control is that each line is ready before. */
    @ParameterizedTest
    @ValueSource(strings = {"262", "276", "260.state", "260.federal", "264.state", "264.federal"})
    void oneUncheckedValueKeepsTheLineFromReady(String code) {
        PensionCase all = bought(ONE);
        String line = "deductions." + code;
        assertEquals(GuideFieldState.READY, all.line(line).state());

        for (ValueFact value : all.values()) {
            boolean ordinary = value.fieldId().endsWith("paid_ordinary");
            boolean used =
                    switch (code.substring(0, 3)) {
                        case "262", "260" -> ordinary;
                        case "276" -> !ordinary;
                        default -> true;
                    };
            assertEquals(
                    used ? GuideFieldState.NEEDS_CHECK : GuideFieldState.READY,
                    all.lineWithout(line, value).state(),
                    line + " " + value.fieldId());
        }
    }

    /** A wrong reading of line 10.1 could hide a contradiction. */
    @Test
    void anUncheckedContributionToThePensionFundIsEnough() {
        PensionCase no = contribution(withoutFund(SMALL, INCOME), ZERO);
        assertReady(SMALL, no.line("deductions.260.state"));
        ValueFact unread =
                no.values().stream()
                        .filter(value -> value.fieldId().endsWith("pension_fund_ordinary"))
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                GuideFieldState.NEEDS_CHECK,
                no.lineWithout("deductions.260.state", unread).state());
    }

    @ParameterizedTest
    @CsvSource({
        "person1, 262",
        "person1, 260.state",
        "person1, 276",
        "person1, 264.state",
        "pension_fund_p1, 260.state",
        "pension_fund_p1, 264.federal",
    })
    void oneMissingAnswerKeepsTheLineFromReady(String entry, String code) {
        for (PensionCase open :
                List.of(bought(ONE).without(entry), bought(ONE).says(entry, "TEST-text"))) {
            assertNotEquals(GuideFieldState.READY, open.line("deductions." + code).state());
        }
    }

    /** The constants of 2026 are not confirmed yet. */
    @Test
    void withAPreliminaryLimitNoLineIsReady() {
        for (String id : List.of("deductions.260.state", "deductions.264.federal")) {
            GuideField line = bought(ONE).preliminary(id);
            assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), id);
            assertTrue(line.amount().isPresent(), id);
        }
    }

    /** docs/spec/07, section 2: the core never shows READY without an approved source for each. */
    @Test
    void theLinesNameTheSourcesOfTheirRule() {
        assertEquals(
                List.of("zh_guide_2026_part", "estv_circular_18a"),
                shortIds(paid(SMALL).line("deductions.260.state").sourceNeedIds()));
        assertEquals(
                List.of("zh_guide_2026_part", "estv_circular_18a", "ch_bvv3"),
                shortIds(bought(ONE).line("deductions.264.federal").sourceNeedIds()));
        // Without a result there is nothing to prove.
        assertEquals(
                List.of(),
                paid(SMALL).without("line_100").line("deductions.260.state").sourceNeedIds());
    }

    /** Else no source could be approved for it, and the line would never be ready. */
    @Test
    void eachSourceOfARuleIsInTheListOfItsYear() {
        Set<String> needed =
                new ZurichTaxPack()
                        .sources(2026).stream().map(SourceNeed::id).collect(Collectors.toSet());
        Set<String> named =
                new Rules2026()
                        .formulas().stream()
                                .flatMap(formula -> formula.sources().stream())
                                .collect(Collectors.toSet());

        assertEquals(
                Set.of(
                        PensionFormulas.CIRCULAR_18A,
                        PensionFormulas.BVV_3,
                        FlatJobCosts.FEDERAL_ORDER,
                        AssetCosts.SOURCE,
                        TwoEarners.CIRCULAR_30),
                named);
        assertTrue(needed.containsAll(named), "needed: " + needed);
    }

    private static List<String> shortIds(List<String> sources) {
        return sources.stream().map(id -> id.replace("ch-zh-tax.src.", "")).toList();
    }
}
