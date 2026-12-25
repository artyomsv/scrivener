package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideFieldState;
import java.util.Set;

/** The state of a line that the pack supports (docs/spec/07, 10.3). */
final class LineState {

    /** Why a line cannot be ready. One is enough. */
    enum Reason {
        VALUE_NOT_CHECKED,
        ANSWER_MISSING,
        LINE_NOT_READY,
        CONSTANT_PRELIMINARY,
        DOUBT
    }

    enum Content {
        /** No value, no own entry and no other line. */
        NOTHING,
        /** Something points to the line, but the pack has no formula yet. */
        NOT_CALCULATED,
        /** The formula found that there is nothing to write. This is not 0. */
        NO_RESULT,
        RESULT
    }

    private LineState() {}

    static GuideFieldState of(Content content, Set<Reason> reasons) {
        if (content == Content.NOTHING) {
            return GuideFieldState.EMPTY;
        }
        if (!reasons.isEmpty()) {
            return GuideFieldState.NEEDS_CHECK;
        }
        return switch (content) {
            case RESULT -> GuideFieldState.READY;
            case NO_RESULT -> GuideFieldState.EMPTY;
            default -> GuideFieldState.NEEDS_CHECK;
        };
    }
}
