package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.Step;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** T-PAC-03: the steps of a calculation, and which amounts nobody can count with. */
@Covers({"FR-80", "FR-81"})
class StepsTest {

    private static final BigDecimal CENT = new BigDecimal("0.01");

    @Test
    void eachCallIsAStepWithItsNumbers() {
        Steps steps = new Steps();
        BigDecimal sum = steps.sum(List.of(Operands.amount(CENT), Operands.amount(CENT)));
        BigDecimal least = steps.min(List.of(Operands.amount(sum), Operands.amount(CENT)));
        BigDecimal part = steps.percent(sum, constant("50", Unit.PERCENT));

        assertAmount("0.02", sum);
        assertAmount("0.01", least);
        assertAmount("0.01", part);
        assertEquals(
                List.of("ch-zh-tax.step.sum", "ch-zh-tax.step.min", "ch-zh-tax.step.percent"),
                steps.all().stream().map(Step::labelKey).toList());
        assertEquals(new Money(sum, "CHF"), steps.all().getFirst().result());
        assertEquals(2, steps.all().getFirst().operands().size());
    }

    /** docs/spec/07, 10.5: half up. */
    @ParameterizedTest
    @CsvSource({"0.00, 0", "0.49, 0", "0.50, 1", "0.99, 1"})
    void theLastStepIsInWholeFrancs(String exact, String rounded) {
        Steps steps = new Steps();

        assertEquals(new BigDecimal(rounded), steps.round(new BigDecimal(exact)));
        assertEquals(
                Optional.of(new Money(new BigDecimal(exact), "CHF")),
                steps.all().getFirst().operands().getFirst().money());
    }

    /** A rate or a number of days is no money. */
    @Test
    void onlyAConstantInFrancsIsMoney() {
        Operand limit = Operands.constant(constant("0.01", Unit.CHF));
        assertEquals(Optional.of(new Money(CENT, "CHF")), limit.money());
        assertEquals(Optional.of(TestRules.CONSTANT), limit.constantId());

        Operand perKm = Operands.constant(constant("0.01", Unit.CHF_PER_KM));
        assertEquals(Optional.of(new Money(CENT, "CHF")), perKm.money());

        Operand rate = Operands.constant(constant("0.01", Unit.PERCENT));
        assertEquals(Optional.empty(), rate.money());
        assertEquals(Optional.of(CENT), rate.number());
    }

    @Test
    void anotherCurrencyOrAnAmountBelowZeroIsNotUsable() {
        assertTrue(Steps.isUsable(Optional.of(new Money(BigDecimal.ZERO, "CHF"))));
        assertFalse(Steps.isUsable(Optional.of(new Money(CENT.negate(), "CHF"))));
        assertFalse(Steps.isUsable(Optional.of(new Money(CENT, "EUR"))));
        assertFalse(Steps.isUsable(Optional.empty()));
    }

    private static void assertAmount(String expected, BigDecimal found) {
        assertEquals(0, new BigDecimal(expected).compareTo(found), expected + ", not " + found);
    }

    private static RuleConstant constant(String value, Unit unit) {
        return new RuleConstant(
                TestRules.CONSTANT,
                1970,
                Column.BOTH,
                new BigDecimal(value),
                unit,
                TestRules.SOURCE,
                "TEST-place",
                LocalDate.EPOCH,
                Status.CONFIRMED);
    }
}
