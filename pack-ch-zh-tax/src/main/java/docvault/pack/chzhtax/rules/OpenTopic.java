package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A topic of a paper that the pack does not support, and the lines of the form that it opens
 * (docs/spec/07, 10.2).
 *
 * @param lines as section and code
 */
record OpenTopic(String word, Who who, List<String> lines) {

    /** The first one counts when two papers point to a line. */
    private static final List<String> NOTES =
            List.of(GuideNotes.TOPIC_UNCLEAR, GuideNotes.TOPIC_UNKNOWN);

    private static final Paper PAPER = new Paper("unsupported_tax_paper", "topic", List.of());

    OpenTopic {
        lines = List.copyOf(lines);
    }

    /**
     * Why a line is open.
     *
     * @param values the topics of the papers that point to it
     * @param doubt the note for the user, when one of the papers has not one topic that a person
     *     checked and the pack knows. A paper without a topic has no value, so the values alone do
     *     not say it
     */
    // holds content
    record Pointer(List<ValueFact> values, Optional<String> doubt) {

        static final Pointer NONE = new Pointer(List.of(), Optional.empty());

        Pointer {
            values = List.copyOf(values);
        }

        private Pointer and(Pointer other) {
            return new Pointer(
                    Stream.concat(values.stream(), other.values.stream()).toList(),
                    Stream.of(doubt, other.doubt)
                            .flatMap(Optional::stream)
                            .min(Comparator.comparingInt(NOTES::indexOf)));
        }

        boolean isSure() {
            return doubt.isEmpty();
        }

        @Override
        public String toString() {
            return "Pointer[values " + values.size() + "]";
        }
    }

    /** The lines that a paper points to. */
    static Map<String, Pointer> lines(
            List<OpenTopic> topics, YearFacts facts, Household household) {
        Map<String, Pointer> open = new HashMap<>();
        for (DocumentFact document : facts.documents()) {
            if (PAPER.isOf(document)) {
                List<ValueFact> values = PAPER.values(document);
                boolean isChecked = values.size() == 1 && StepCheck.areChecked(values);
                List<OpenTopic> named = isChecked ? named(topics, values.getFirst()) : List.of();
                Pointer pointer = new Pointer(values, doubt(isChecked, named));
                (named.isEmpty() ? topics : named)
                        .stream()
                                .filter(topic ->
                                        isChecked
                                                ? household.owns(topic.who, document) != Match.NO
                                                : household.has(topic.who))
                                .flatMap(topic -> topic.lines.stream())
                                .distinct()
                                .forEach(line -> open.merge(line, pointer, Pointer::and));
            }
        }
        return open;
    }

    private static Optional<String> doubt(boolean isChecked, List<OpenTopic> named) {
        if (!isChecked) {
            return Optional.of(GuideNotes.TOPIC_UNCLEAR);
        }
        return named.isEmpty() ? Optional.of(GuideNotes.TOPIC_UNKNOWN) : Optional.empty();
    }

    /** Empty for a word that the pack does not know. Then all topics are open, never none. */
    private static List<OpenTopic> named(List<OpenTopic> topics, ValueFact word) {
        return topics.stream().filter(topic -> topic.word.equals(word.text())).toList();
    }
}
