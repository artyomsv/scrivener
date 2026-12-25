package docvault.pack.chzhtax.rules;

import docvault.pack.api.Money;
import docvault.pack.api.OwnEntry;
import docvault.pack.api.Step;
import docvault.pack.api.YearFacts;
import java.util.List;
import java.util.Map;

/** A calculation of docs/spec/07, section 11, for one form line. */
interface Formula {

    /** The ID of the form line that gets the result. */
    String lineId();

    /**
     * The last step holds the result. No step means that there is no result, which is not 0.
     *
     * @param linesAbove the results so far, by the ID of their form line
     */
    List<Step> steps(YearFacts facts, List<OwnEntry> entries, Map<String, Money> linesAbove);
}
