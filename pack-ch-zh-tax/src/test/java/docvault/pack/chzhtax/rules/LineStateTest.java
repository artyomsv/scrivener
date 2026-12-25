package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.GuideFieldState;
import docvault.pack.chzhtax.rules.LineState.Content;
import docvault.pack.chzhtax.rules.LineState.Reason;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** T-PAC-03: the states of docs/spec/07, 10.3. */
@Covers("FR-81")
class LineStateTest {

    @ParameterizedTest
    @CsvSource({
        "NOTHING, EMPTY",
        "NOT_CALCULATED, NEEDS_CHECK",
        "NO_RESULT, EMPTY",
        "RESULT, READY"
    })
    void withoutAReasonTheContentDecides(Content content, GuideFieldState state) {
        assertEquals(state, LineState.of(content, Set.of()));
    }

    @ParameterizedTest
    @EnumSource(Reason.class)
    void oneReasonIsEnough(Reason reason) {
        for (Content content : Set.of(Content.NOT_CALCULATED, Content.NO_RESULT, Content.RESULT)) {
            assertEquals(GuideFieldState.NEEDS_CHECK, LineState.of(content, Set.of(reason)));
        }
    }
}
