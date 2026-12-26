package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.ValueType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** T-PAC-04 for form 370: a bill that is not complete is a question, and never an amount. */
@Covers({"FR-80", "FR-81"})
class MedicalBillTest {

    private static TestPaper bill(String listed) {
        return new TestPaper("bill", "medical_bill", TestYear.PRIMARY)
                .word("cost_group", ValueType.TEXT, "DENTIST")
                .word("in_insurer_overview", ValueType.YES_NO, listed);
    }

    private static Map<String, GuideField> guide(TestPaper paper) {
        TestYear year = TestYear.couple().document(paper.build());
        return TestRules.guide(new Rules2026(), year.facts(), year.entries());
    }

    private static void assertOpen(Map<String, GuideField> guide, String... lines) {
        for (String line : lines) {
            assertEquals(GuideFieldState.NEEDS_CHECK, guide.get(line).state(), line);
            assertEquals(Optional.empty(), guide.get(line).amount(), line);
        }
    }

    @Test
    void aBillWithoutTheReimbursedAmountIsAQuestion() {
        Map<String, GuideField> guide = guide(bill("false").francs("amount_total", "0.01"));
        assertOpen(guide, "health.308", "health.318", "health.320.state");
        assertEquals(Optional.of(HealthTexts.REFUND_MISSING), guide.get("health.308").noteKey());

        assertOpen(guide(bill("false").francs("amount_reimbursed", "0.01")), "health.302");
    }

    /** The overview of the insurer has it. */
    @Test
    void aBillInTheOverviewAsksNothing() {
        Map<String, GuideField> guide = guide(bill("true"));
        for (String line : List.of("health.302", "health.308")) {
            assertEquals(GuideFieldState.EMPTY, guide.get(line).state(), line);
        }
    }
}
