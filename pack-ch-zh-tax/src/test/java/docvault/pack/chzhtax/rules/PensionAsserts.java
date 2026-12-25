package docvault.pack.chzhtax.rules;

import static docvault.pack.chzhtax.rules.PensionCase.SMALL;
import static docvault.pack.chzhtax.rules.PensionCase.money;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The usual cases of the rules C14, C15 and C19, and what a line must say. */
final class PensionAsserts {

    private PensionAsserts() {}

    static PensionCase paid(BigDecimal amount) {
        return PensionCase.single().ordinary(amount);
    }

    static PensionCase withoutFund(BigDecimal paid, BigDecimal income) {
        return paid(paid).says("pension_fund_p1", "NO").without("line_100").own("line_100", income);
    }

    static PensionCase bought(BigDecimal amount) {
        return paid(SMALL).purchase(amount, "2025");
    }

    static PensionCase salary(PensionCase known, String field, BigDecimal amount) {
        return known.paper("salary_certificate", TestYear.PRIMARY, Map.of(field, money(amount)));
    }

    /** A whole certificate: without its net salary the income of the person would be open. */
    static PensionCase contribution(PensionCase known, BigDecimal amount) {
        return known.paper(
                "salary_certificate",
                TestYear.PRIMARY,
                Map.of(
                        "net_salary",
                        money(amount),
                        "side_job",
                        "false",
                        "pension_fund_ordinary",
                        money(amount)));
    }

    static void assertReady(BigDecimal amount, GuideField line) {
        assertEquals(GuideFieldState.READY, line.state(), line.id() + " " + line.noteKey());
        assertAmount(amount, line);
    }

    static void assertAmount(BigDecimal amount, GuideField line) {
        BigDecimal found = line.amount().map(Money::amount).orElseThrow();
        assertEquals(0, amount.compareTo(found), line.id() + ": " + amount + ", not " + found);
        assertEquals(line.amount().get(), line.steps().getLast().result());
    }

    static void assertDoubt(String note, GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state(), line.id());
        assertEquals(Optional.of(note), line.noteKey(), line.id());
    }

    /** No amount: a deduction that the law does not give must not come into the total. */
    static void assertRefused(String note, PensionCase known) {
        for (String column : List.of("state", "federal")) {
            GuideField line = known.line("deductions.264." + column);
            assertDoubt(note, line);
            assertEquals(Optional.empty(), line.amount());
        }
    }
}
