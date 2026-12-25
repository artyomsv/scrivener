package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
     * What a formula found out.
     *
     * @param steps the last one holds the result. No step means that there is no result, which is
     *     not 0
     * @param doubt the key of a note, if a person must look at the line, for example because two
     *     values contradict
     * @param note the key of a note that only explains the result. The line can be ready with it
     */
    // holds content
    record Result(List<Step> steps, Optional<String> doubt, Optional<String> note) {

        public Result {
            steps = List.copyOf(steps);
        }

        public Result(List<Step> steps, Optional<String> doubt) {
            this(steps, doubt, Optional.empty());
        }

        @Override
        public String toString() {
            return "Result[steps " + steps.size() + "]";
        }
    }
}
