package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.chzhtax.rules.Paper.Choice;
import java.util.List;

/**
 * Papers that go with the form (docs/spec/07, section 14).
 *
 * @param lines the lines, as section and code, that need these papers
 * @param rows where the rows of the list come from. Empty if the form asks for no list
 */
record AttachmentRule(
        String shortId, List<Kind> papers, List<String> lines, Need need, List<RowSource> rows) {

    enum Need {
        IF_USED,
        /** A paper of this kind is needed as soon as it is there. */
        WITH_PAPER,
        NEVER
    }

    AttachmentRule {
        papers = List.copyOf(papers);
        lines = List.copyOf(lines);
        rows = List.copyOf(rows);
    }

    /** Also the key of its text. */
    String id() {
        return "ch-zh-tax.att." + shortId;
    }

    boolean takes(DocumentFact document) {
        return papers.stream().anyMatch(kind -> kind.holds(document));
    }

    /**
     * A document type, or a part of it.
     *
     * @param choices all of them must fit. What nobody checked fits, so no paper gets lost
     */
    record Kind(String type, List<Choice> choices) {

        static Kind of(String type, Choice... choices) {
            return new Kind(type, List.of(choices));
        }

        private boolean holds(DocumentFact document) {
            return document.documentTypeId().equals("ch-zh-tax." + type)
                    && choices.stream().noneMatch(choice -> choice.match(document) == Match.NO);
        }
    }
}
