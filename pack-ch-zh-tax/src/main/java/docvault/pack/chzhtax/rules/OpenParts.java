package docvault.pack.chzhtax.rules;

import docvault.pack.api.GuideField;
import docvault.pack.api.GuideFieldState;
import docvault.pack.chzhtax.rules.Formula.Result;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** What a line says while another line that goes to it has no amount (docs/spec/07, 10.4). */
final class OpenParts {

    /** Such a line needs nothing more from the user. */
    static final Set<GuideFieldState> SETTLED =
            Set.of(GuideFieldState.READY, GuideFieldState.EMPTY, GuideFieldState.IMPORT_IN_FORM);

    private OpenParts() {}

    /** Without a result. The note of the other line says why, if it has one. */
    static Optional<Result> missing(Set<String> parts, List<GuideField> others) {
        return others.stream()
                .filter(field -> parts.contains(field.id()) && isOpen(field))
                .findFirst()
                .map(field -> field.noteKey().orElse(GuideNotes.PART_MISSING))
                .map(note -> new Result(List.of(), Optional.empty(), Optional.of(note)));
    }

    /** The same result. If a line is not in it yet, a note says so, also through a second line. */
    static Result withNote(Result result, Set<String> leftOut, List<GuideField> others) {
        boolean open =
                others.stream()
                        .filter(field -> leftOut.contains(field.id()))
                        .anyMatch(field -> isOpen(field) && !hasTheNote(field));
        return open && result.note().isEmpty()
                ? new Result(result.steps(), result.doubt(), Optional.of(GuideNotes.PART_MISSING))
                : result;
    }

    private static boolean isOpen(GuideField field) {
        return field.amount().isEmpty() && !SETTLED.contains(field.state());
    }

    private static boolean hasTheNote(GuideField field) {
        return field.noteKey().filter(GuideNotes.PART_MISSING::equals).isPresent();
    }
}
