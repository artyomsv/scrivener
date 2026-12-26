package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** A calculation of docs/spec/07, section 11, for one form line. */
interface Formula {

    /** The ID of the form line that gets the result. */
    String lineId();

    /**
     * Runs only if a paper, an own entry or another line points to the line.
     *
     * @param otherLines the amounts of the lines that the inputs of this line name, by their ID
     */
    Result result(YearFacts facts, List<OwnEntry> entries, Map<String, Money> otherLines);

    /**
     * The lines that the result cannot do without. If one of them needs a check and has no amount,
     * the formula does not run: a sum without it would look complete.
     */
    default Set<String> parts(YearFacts facts) {
        return Set.of();
    }

    /** As above, if an own entry can take the place of a line. */
    default Set<String> parts(YearFacts facts, List<OwnEntry> entries) {
        return parts(facts);
    }

    /**
     * The lines that the result leaves out while they need a check and have no amount. The amount
     * of the others stays, and a note says that a line is missing.
     */
    default Set<String> leftOut() {
        return Set.of();
    }

    /**
     * The IDs of the official sources that hold the rule itself. The sources of the constants are
     * known without this.
     */
    default List<String> sources() {
        return List.of();
    }

    /**
     * What a formula found out.
     *
     * @param steps the last one holds the result. No step means that there is no result, which is
     *     not 0
     * @param doubt the key of a note, if a person must look at the line, for example because two
     *     values contradict
     * @param note the key of a note that changes no state: what the pack cannot check
     */
    // holds content
    record Result(List<Step> steps, Optional<String> doubt, Optional<String> note) {

        public Result {
            steps = List.copyOf(steps);
        }

        Result(List<Step> steps, Optional<String> doubt) {
            this(steps, doubt, Optional.empty());
        }

        /** Nothing to write, which is not 0. */
        static Result nothing() {
            return new Result(List.of(), Optional.empty());
        }

        /** No amount, and a person must look. A number that can be wrong would look right. */
        static Result unclear(String note) {
            return new Result(List.of(), Optional.of(note));
        }

        @Override
        public String toString() {
            return "Result[steps " + steps.size() + "]";
        }
    }
}
