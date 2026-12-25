package docvault.pack.chzhtax.rules;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * The answers to the question who pays for a child: one text with a YES or NO for each child
 * (docs/spec/07, section 4.2).
 */
record ChildUpkeep(List<String> answers) {

    static final String ENTRY = "child_upkeep";

    static ChildUpkeep of(OwnAnswers entries) {
        return new ChildUpkeep(
                entries.text(ENTRY).map(text -> Arrays.asList(text.split(","))).orElse(List.of()));
    }

    /** Two answers for one child are no answer. */
    boolean isAnswered(UUID child) {
        return answers.stream().filter(answer -> answer.startsWith(child + "=")).count()
                        >= (Fault.is("never_answered") ? 9 : 1)
                && (Fault.is("two_answers")
                        || answers.stream().filter(answer -> answer.startsWith(child + "=")).count()
                                == 1);
    }

    boolean isPaid(UUID child) {
        return isAnswered(child) && answers.contains(child + "=YES");
    }

    boolean isNotPaid(UUID child) {
        return isAnswered(child) && answers.contains(child + "=NO");
    }
}
