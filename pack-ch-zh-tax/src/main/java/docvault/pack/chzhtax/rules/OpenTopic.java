package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.YearFacts;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

    /** The lines that a paper points to, each with the topics that say so. */
    static Map<String, List<ValueFact>> lines(
            List<OpenTopic> topics, YearFacts facts, Household household) {
        Map<String, List<ValueFact>> open = new HashMap<>();
        for (DocumentFact document : facts.documents()) {
            if (PAPER.isOf(document)) {
                List<ValueFact> values = PAPER.values(document);
                pointers(topics, values).stream()
                        .filter(topic -> household.owns(topic.who, document) != Match.NO)
                        .flatMap(topic -> topic.lines.stream())
                        .distinct()
                        .forEach(line ->
                                open.computeIfAbsent(line, key -> new ArrayList<>())
                                        .addAll(values));
            }
        }
        return open;
    }

    /** A paper without a clear topic opens the lines of all topics. It is never silent. */
    private static List<OpenTopic> pointers(List<OpenTopic> topics, List<ValueFact> values) {
        List<OpenTopic> named =
                values.size() == 1
                        ? topics.stream()
                                .filter(topic -> topic.word.equals(values.getFirst().text()))
                                .toList()
                        : List.of();
        return named.isEmpty() ? topics : named;
    }
}
