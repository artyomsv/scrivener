package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Step;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** What the tests of the rules C23, C30 and C31 look at in a line. */
final class ChildAsserts {

    /** Line 376 in each column. */
    static final String STATE = "deductions.376.state";

    static final String FEDERAL = "deductions.376.federal";
    static final List<String> CHILDCARE = List.of(STATE, FEDERAL);

    private ChildAsserts() {}

    static void assertDoubtInBoth(String note, ChildYear year) {
        CHILDCARE.forEach(id -> assertDoubt(note, year.line(id)));
    }

    static void assertDoubt(String note, GuideField line) {
        assertEquals(GuideFieldState.NEEDS_CHECK, line.state());
        assertEquals(Optional.of(note), line.noteKey());
        assertEquals(Optional.empty(), line.amount());
    }

    static void assertReady(String amount, GuideField line) {
        assertEquals(GuideFieldState.READY, line.state());
        assertEquals(amount, results(line).getLast());
        assertEquals(amount, line.amount().orElseThrow().amount().toPlainString());
    }

    static List<String> results(GuideField line) {
        return line.steps().stream().map(ChildAsserts::result).toList();
    }

    private static String result(Step step) {
        BigDecimal result = step.result().amount();
        return result.signum() == 0 ? "0" : result.stripTrailingZeros().toPlainString();
    }
}
