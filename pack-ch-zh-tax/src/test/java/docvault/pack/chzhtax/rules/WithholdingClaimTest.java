package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.AssetYear.assertDoubt;
import static docvault.pack.chzhtax.rules.AssetYear.assertReady;
import static docvault.pack.chzhtax.rules.AssetYear.interest;
import static docvault.pack.chzhtax.rules.AssetYear.statement;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import docvault.test.Covers;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * T-PAC-04: rule C05. The rounding is from form 340 of 2026, page 4, and from the guide of 2026,
 * page 34 (docs/spec/07, 18.1).
 */
@Covers("FR-52")
class WithholdingClaimTest {

    private static final String STATEMENT = "bank_tax_statement";
    private static final String INCOME_A = "securities.539";
    private static final String INCOME = "securities.150";
    private static final String CLAIM = "securities.540";

    private static String number(Operand operand) {
        return operand.money().orElseThrow().amount().toPlainString();
    }

    /** The last row is the sum and the claim in the example of form 340, page 4. */
    @ParameterizedTest
    @CsvSource({
        "0.00, 0.00, 0.00",
        "0.49, 0.17, 0.00",
        "0.50, 0.18, 0.35",
        "1.00, 0.35, 0.35",
        "1409.00, 493.15, 493.15"
    })
    void theClaimIsAShareOfTheRoundedColumnA(String income, String tax, String claim) {
        assertReady(statement("0.01", income, "0.00", tax), CLAIM, claim);
    }

    /** The first two rows are the examples of the canton. */
    @ParameterizedTest
    @CsvSource({
        "30.224, 30.20",
        "30.875, 30.90",
        "0.00, 0.00",
        "0.01, 0.00",
        "0.0249, 0.00",
        "0.025, 0.05",
        "0.05, 0.05",
        "0.0749, 0.05",
        "0.075, 0.10"
    })
    void theClaimIsRoundedToFiveRappen(String exact, String rounded) {
        Step step =
                AmountSteps.toFiveRappen(
                        AmountSteps.result(
                                AmountSteps.step("test", List.of(), new BigDecimal(exact))));

        assertEquals(rounded, step.result().amount().toPlainString());
        assertEquals(exact, number(step.operands().getFirst()));
    }

    /** An own amount for column A can have Rappen: 0.35 x 0.20 = 0.07. */
    @Test
    void anOwnAmountKeepsItsRappen() {
        AssetYear year = AssetYear.couple().amount("line_539", "0.20");
        assertReady(year, INCOME_A, "0.20");
        assertReady(year, CLAIM, "0.05");
        assertReady(year, INCOME, "0");

        assertReady(AssetYear.couple().amount("line_540", "0.01"), CLAIM, "0.01");
    }

    /** Part 07, 7.3: up to 1.00 for a statement and up to 0.05 for an account. */
    @ParameterizedTest
    @CsvSource({
        "bank_tax_statement, 1.35, true",
        "bank_tax_statement, 1.36, false",
        "bank_tax_statement, 0.00, true",
        "bank_interest_statement, 0.40, true",
        "bank_interest_statement, 0.41, false",
        "bank_interest_statement, 0.30, true",
        "bank_interest_statement, 0.29, false"
    })
    void aClaimThatDoesNotFitIsADoubt(String type, String tax, boolean fits) {
        AssetYear year =
                type.equals(STATEMENT)
                        ? statement("0.01", "1.00", "0.00", tax)
                        : interest("1.00", tax);

        if (fits) {
            assertReady(year, CLAIM, "0.35");
        } else {
            assertDoubt(year, CLAIM, "claim_differs");
            assertEquals("0.35", year.amountOf(CLAIM));
        }
    }

    /** The sums are equal here, so only the look at each paper finds the fault. */
    @Test
    void twoWrongClaimsDoNotHideEachOther() {
        AssetYear year =
                statement("0.01", "10.00", "0.00", "0.00")
                        .paper(
                                STATEMENT,
                                "tax_value_total=0.01",
                                "income_a=0.00",
                                "income_b=0.00",
                                "withholding_claim=3.50");

        assertEquals("3.50", year.amountOf(CLAIM));
        assertDoubt(year, CLAIM, "claim_differs");
    }

    @Test
    void anOwnColumnAThatContradictsThePapersIsADoubt() {
        AssetYear year = statement("0.01", "1.00", "0.00", "0.35").amount("line_539", "10.00");

        assertEquals("3.50", year.amountOf(CLAIM));
        assertDoubt(year, CLAIM, "claim_differs");
    }

    @Test
    void aStatementWithoutItsClaimIsADoubt() {
        assertDoubt(
                AssetYear.couple()
                        .paper(STATEMENT, "tax_value_total=0.01", "income_a=0.01", "income_b=0.00"),
                CLAIM,
                "list_value_missing");
        assertReady(
                AssetYear.couple()
                        .paper(STATEMENT, "tax_value_total=0.01", "income_a=0.00", "income_b=0.00"),
                CLAIM,
                "0.00");
    }

    /** The real constant is preliminary, so today nobody gets a ready claim. */
    @Test
    void thePreliminaryRateKeepsTheClaimFromReady() {
        AssetYear year = statement("0.01", "1.00", "0.00", "0.35");
        Map<String, GuideField> guide =
                TestRules.guide(new Rules2026(), year.facts(), year.entries());

        assertEquals(GuideFieldState.NEEDS_CHECK, guide.get(CLAIM).state());
        assertEquals(GuideFieldState.READY, guide.get(INCOME_A).state());
    }
}
