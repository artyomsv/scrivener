package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import java.util.List;

/**
 * A value of a paper that goes to a line.
 *
 * @param type the short ID of the document type
 * @param field the short ID of the field
 * @param choices all of them must fit
 */
record Paper(String type, String field, List<Choice> choices) {

    private static final String PACK = "ch-zh-tax.";

    Paper {
        choices = List.copyOf(choices);
    }

    boolean isOf(DocumentFact document) {
        return document.documentTypeId().equals(PACK + type);
    }

    List<ValueFact> values(DocumentFact document) {
        return values(document, field);
    }

    private static List<ValueFact> values(DocumentFact document, String field) {
        return document.values().stream()
                .filter(value -> value.fieldId().equals(PACK + field))
                .toList();
    }

    /**
     * Another field of the same paper decides about the line.
     *
     * @param words the words that send the value to this line
     * @param others all other words of the field
     */
    record Choice(String field, List<String> words, List<String> others) {

        static Choice yes(String field) {
            return new Choice(field, List.of("true"), List.of("false"));
        }

        static Choice no(String field) {
            return new Choice(field, List.of("false"), List.of("true"));
        }

        /** The other line of the two that share the field. */
        Choice opposite() {
            return new Choice(field, /* words= */ others, /* others= */ words);
        }

        List<ValueFact> values(DocumentFact document) {
            return Paper.values(document, field);
        }

        /** What nobody checked sends the value nowhere else: the line then says "check". */
        Match match(DocumentFact document) {
            List<ValueFact> found = values(document);
            if (found.size() != 1) {
                return Match.OPEN;
            }
            ValueFact only = found.getFirst();
            if (only.state() != ValueState.CHECKED || words.contains(only.text())) {
                return Match.YES;
            }
            return others.contains(only.text()) ? Match.NO : Match.OPEN;
        }
    }
}
