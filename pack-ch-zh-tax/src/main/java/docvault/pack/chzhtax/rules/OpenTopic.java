package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * A topic of a paper that the pack does not support, and the lines of the form that it opens
 * (docs/spec/07, 10.2).
 *
 * @param lines as section and code
 */
record OpenTopic(String word, Who who, List<String> lines) {

    private static final Paper PAPER = new Paper("unsupported_tax_paper", "topic", List.of());

    OpenTopic {
        lines = List.copyOf(lines);
    }

    /**
     * Why a line is open.
     *
     * @param values the topics of the papers that point to it
     * @param isSure false when one of the papers has no topic that a person checked and the pack
     *     knows
     */
    // holds content
    record Pointer(List<ValueFact> values, boolean isSure) {

        static final Pointer NONE = new Pointer(List.of(), true);

        Pointer {
            values = List.copyOf(values);
        }

        private Pointer and(Pointer other) {
            return new Pointer(
                    Stream.concat(values.stream(), other.values.stream()).toList(),
                    isSure && other.isSure);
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
                boolean isChecked =
                        values.size() == 1
                                && values.getFirst().state()
                                        != docvault.pack.api.ValueState.UNCLEAR;
                List<OpenTopic> named = isChecked ? named(topics, values.getFirst()) : List.of();
                Pointer pointer = new Pointer(values, !named.isEmpty());
                (isChecked ? named : topics)
                        .stream()
                                .filter(topic ->
                                        isChecked
                                                ? household.owns(topic.who, document) != Match.NO
                                                : household.owns(topic.who, document) == Match.YES)
                                .flatMap(topic -> topic.lines.stream())
                                .distinct()
                                .forEach(line -> open.merge(line, pointer, Pointer::and));
            }
        }
        return open;
    }

    /** Empty for a word that the pack does not know. Then all topics are open, never none. */
    private static List<OpenTopic> named(List<OpenTopic> topics, ValueFact word) {
        return topics.stream().filter(topic -> topic.word.equals(word.text())).toList();
    }
}
