package docvault.pack.chzhtax.rules;

import docvault.pack.api.ListRow;
import docvault.pack.api.YearFacts;
import java.util.List;

/** Makes rows of a printed list (docs/spec/07, section 14). */
interface RowSource {

    List<ListRow> rows(YearFacts facts, UsedLines guide);
}
