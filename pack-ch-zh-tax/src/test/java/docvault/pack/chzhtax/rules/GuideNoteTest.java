package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.api.Step;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** T-PAC-03: which note a line shows. What the pack cannot check does not block the line. */
@Covers({"FR-80", "FR-81"})
class GuideNoteTest {

    private static final Optional<String> NOTE = Optional.of("ch-zh-tax.note.test_note");
    private static final Optional<String> DOUBT = Optional.of("ch-zh-tax.note.test_doubt");

    @Test
    void aNoteAloneBlocksNothing() {
        assertLine(GuideFieldState.READY, NOTE, line(Optional.empty(), NOTE, TestYear.complete()));
    }

    @Test
    void aNoteNeverHidesADoubt() {
        assertLine(GuideFieldState.NEEDS_CHECK, DOUBT, line(DOUBT, NOTE, TestYear.complete()));
    }

    @Test
    void aNoteNeverHidesAMissingAnswer() {
        assertLine(
                GuideFieldState.NEEDS_CHECK,
                Optional.of(GuideNotes.ANSWER_MISSING),
                line(Optional.empty(), NOTE, TestYear.complete().without("person1")));
    }

    private static GuideField line(Optional<String> doubt, Optional<String> note, TestYear year) {
        List<Step> steps = TestRules.result(TestRules.constant()).steps();
        RuleSet rules = new TestRules(Status.CONFIRMED, line -> new Result(steps, doubt, note));
        return TestRules.guide(rules, year.facts(), year.entries()).get("income.100");
    }

    private static void assertLine(GuideFieldState state, Optional<String> note, GuideField line) {
        assertEquals(state, line.state());
        assertEquals(note, line.noteKey());
    }
}
