package docvault.service.period;

import docvault.pack.api.ChecklistItem;
import java.util.List;

/**
 * The papers of a year as the user sees them.
 *
 * @param hasPreviousYear false when nothing is known about the year before
 * @param openDuplicates papers that are not counted, because the user must answer a question first
 * @param documentsWithoutType papers that are not counted, because nobody knows their type
 * @param documentsWithoutYear papers of the whole vault that are in no year, because nobody knows
 *     it
 */
// holds content
record Checklist(
        boolean hasPreviousYear,
        List<ChecklistItem> items,
        int openDuplicates,
        int documentsWithoutType,
        int documentsWithoutYear) {

    Checklist {
        items = List.copyOf(items);
    }

    @Override
    public String toString() {
        return "Checklist[items " + items.size() + "]";
    }
}
